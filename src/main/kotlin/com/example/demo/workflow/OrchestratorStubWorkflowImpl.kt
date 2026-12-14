package com.example.demo.workflow

import com.example.demo.config.UnknownAckPolicy
import com.fasterxml.jackson.databind.JsonNode
import io.temporal.common.converter.DataConverterException
import io.temporal.failure.ApplicationFailure
import io.temporal.failure.ChildWorkflowFailure
import io.temporal.workflow.Workflow

/**
 * The part of the OM top-level orchestrator that sits at the ODM boundary: start W1 as a child on ODM's task queue,
 * wait for its ACK, and track the simulated order state. Deterministic: no I/O, clocks or randomness besides Workflow APIs.
 */
class OrchestratorStubWorkflowImpl : OrchestratorStubWorkflow {

    private val log = Workflow.getLogger(OrchestratorStubWorkflowImpl::class.java)
    private lateinit var state: StubState

    override fun run(input: StubRunInput): StubRunResult {
        val config = input.config
        val info = Workflow.getInfo()
        state = initialState(input, info.workflowId, info.runId)

        val odmInput = OrchestratorIdInjector(config.orchestratorId).inject(input.payload, info.workflowId)
        state = state.copy(odmInput = odmInput)

        return try {
            recordAck(AckInterpreter(config.result), config.result.onUnknown, startAndAwaitW1(config, odmInput))
        } catch (failure: ChildWorkflowFailure) {
            recordFailure(failureTypeOf(failure), failureMessageOf(failure))
        } catch (failure: DataConverterException) {
            recordFailure(failure.javaClass.simpleName, failure.message)
        }.also { log.info("Stub run finished: orderState={} ackStatus={}", it.orderState, it.ackStatus) }
    }

    override fun getState(): StubState = state

    private fun startAndAwaitW1(config: StubRunConfig, odmInput: JsonNode): JsonNode? {
        val child = Workflow.newUntypedChildWorkflowStub(config.workflowType, ChildOptionsFactory.build(config))
        val ack = child.executeAsync(JsonNode::class.java, odmInput)
        state = state.copy(odmRunId = child.execution.get().runId)
        return ack.get()
    }

    private fun recordAck(
        interpreter: AckInterpreter,
        onUnknown: UnknownAckPolicy,
        rawAck: JsonNode?,
    ): StubRunResult {
        val ack = interpreter.interpret(rawAck)
        state = state.copy(rawAck = rawAck, deviationId = ack.deviationId, errors = ack.errors)
        return when (effectiveStatus(ack.status, onUnknown)) {
            AckStatus.ACCEPTED -> complete(OrderState.DEVIATION_HOLD, AckStatus.ACCEPTED).also { holdOrder() }
            AckStatus.REJECTED -> complete(state.orderState, AckStatus.REJECTED).also { forwardAck(AckStatus.REJECTED) }
            else -> recordFailure("UnknownAck", "ACK could not be interpreted and result.onUnknown=FAIL")
        }
    }

    private fun effectiveStatus(status: AckStatus, onUnknown: UnknownAckPolicy): AckStatus = when {
        status != AckStatus.UNKNOWN -> status
        onUnknown == UnknownAckPolicy.TREAT_AS_ACCEPTED -> AckStatus.ACCEPTED
        onUnknown == UnknownAckPolicy.TREAT_AS_REJECTED -> AckStatus.REJECTED
        else -> AckStatus.UNKNOWN
    }

    private fun holdOrder() {
        forwardAck(AckStatus.ACCEPTED)
        addEvent(StubEvent.ORDER_VISIBILITY_DEVIATION_HOLD, null)
    }

    private fun forwardAck(status: AckStatus) = addEvent(StubEvent.ACK_FORWARDED_TO_OE_OEP, "ackStatus=$status")

    private fun recordFailure(type: String?, message: String?): StubRunResult {
        state = state.copy(failureType = type, failureMessage = message)
        addEvent(StubEvent.INTAKE_FAILED, "$type: $message")
        return complete(OrderState.INTAKE_FAILED, AckStatus.FAILED)
    }

    private fun complete(orderState: OrderState, ackStatus: AckStatus): StubRunResult {
        state = state.copy(orderState = orderState, ackStatus = ackStatus, completedAtMillis = Workflow.currentTimeMillis())
        return StubRunResult(orderState, ackStatus, state.deviationId)
    }

    private fun addEvent(type: String, detail: String?) {
        log.info("Simulated event {} {}", type, detail ?: "")
        state = state.copy(events = state.events + StubEvent(type, Workflow.currentTimeMillis(), detail))
    }

    private fun initialState(input: StubRunInput, workflowId: String, runId: String) = StubState(
        orchestratorWorkflowId = workflowId,
        orchestratorRunId = runId,
        payload = input.payload,
        odmNamespace = input.config.namespace,
        odmTaskQueue = input.config.taskQueue,
        odmWorkflowType = input.config.workflowType,
        odmWorkflowId = input.config.odmWorkflowId,
        startedAtMillis = Workflow.currentTimeMillis(),
    )

    private fun failureTypeOf(failure: ChildWorkflowFailure): String {
        val cause = failure.cause
        return (cause as? ApplicationFailure)?.type ?: (cause ?: failure).javaClass.simpleName
    }

    private fun failureMessageOf(failure: ChildWorkflowFailure): String? {
        val cause = failure.cause
        return (cause as? ApplicationFailure)?.originalMessage ?: cause?.message ?: failure.message
    }
}
