package com.example.demo.service

import com.example.demo.api.DeviationResponse
import com.example.demo.config.ApiProperties
import com.example.demo.config.OdmIntakeProperties
import com.example.demo.config.ResponseMode
import com.example.demo.workflow.AckStatus
import com.example.demo.workflow.StubState
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory

/** [acknowledged] is true when the ACK was recorded before responding (HTTP 200), false when only started (HTTP 202). */
data class IntakeResult(val response: DeviationResponse, val acknowledged: Boolean)

class DeviationIntakeService(
    private val api: ApiProperties,
    private val odm: OdmIntakeProperties,
    private val preparer: PayloadPreparer,
    private val planner: RunPlanner,
    private val launcher: StubWorkflowLauncher,
    private val mapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(DeviationIntakeService::class.java)

    fun submit(rawBody: ByteArray): IntakeResult {
        val plan = planner.plan(preparer.prepare(rawBody))
        val runId = launcher.start(plan.orchestratorWorkflowId, plan.input)
        log.info("Started orchestratorWorkflowId={} odmWorkflowId={}", plan.orchestratorWorkflowId, plan.odmWorkflowId)

        val started = DeviationResponse(plan.orchestratorWorkflowId, runId, plan.odmWorkflowId, odm.taskQueue, odm.namespace)
        if (api.responseMode == ResponseMode.ASYNC) return IntakeResult(started, acknowledged = false)
        return awaitAck(started)
    }

    private fun awaitAck(started: DeviationResponse): IntakeResult {
        if (!launcher.awaitCompletion(started.orchestratorWorkflowId, api.ackWaitTimeout)) {
            return IntakeResult(started.copy(ackStatus = AckStatus.PENDING.name), acknowledged = false)
        }
        return IntakeResult(withAck(started, launcher.queryState(started.orchestratorWorkflowId)), acknowledged = true)
    }

    private fun withAck(started: DeviationResponse, state: StubState) = started.copy(
        ackStatus = state.ackStatus.name,
        deviationId = state.deviationId,
        errors = plain(state.errors),
        rawAck = plain(state.rawAck),
        orderState = state.orderState.name,
        failureType = state.failureType,
        failureMessage = state.failureMessage,
    )

    /** Converts to plain maps/lists so Spring MVC's JSON stack (a different Jackson major) can render it. */
    private fun plain(node: JsonNode?): Any? = node?.let { mapper.convertValue(it, Any::class.java) }
}
