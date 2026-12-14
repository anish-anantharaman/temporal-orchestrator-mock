package com.example.demo.workflow

import com.example.demo.config.ChildOptionsProperties
import com.example.demo.config.OrchestratorIdProperties
import com.example.demo.config.ResultProperties
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode

/** Simulated order state held by the stub. Only these three states exist at this boundary. */
enum class OrderState { NEW, DEVIATION_HOLD, INTAKE_FAILED }

/** PENDING until W1 answers; FAILED when W1 never produced a usable ACK. */
enum class AckStatus { PENDING, ACCEPTED, REJECTED, UNKNOWN, FAILED }

/** Fully resolved configuration for one run. Resolved by the starter so config changes never affect running workflows. */
data class StubRunConfig(
    val workflowType: String,
    val namespace: String,
    val taskQueue: String,
    val odmWorkflowId: String,
    val childOptions: ChildOptionsProperties,
    val orchestratorId: OrchestratorIdProperties,
    val result: ResultProperties,
)

data class StubRunInput(val payload: ObjectNode, val config: StubRunConfig)

data class StubRunResult(val orderState: OrderState, val ackStatus: AckStatus, val deviationId: String?)

data class StubEvent(val type: String, val atMillis: Long, val detail: String? = null) {
    companion object {
        const val ACK_FORWARDED_TO_OE_OEP = "ACK_FORWARDED_TO_OE_OEP"
        const val ORDER_VISIBILITY_DEVIATION_HOLD = "ORDER_VISIBILITY_DEVIATION_HOLD"
        const val INTAKE_FAILED = "INTAKE_FAILED"
    }
}

/** What the `getState` query returns. */
data class StubState(
    val orchestratorWorkflowId: String,
    val orchestratorRunId: String,
    val orderState: OrderState = OrderState.NEW,
    /** The payload exactly as the stub received it (after template merge, before orchestrator-ID injection). */
    val payload: ObjectNode,
    /** What was actually handed to W1 (payload plus injected orchestrator ID). */
    val odmInput: ObjectNode? = null,
    val odmNamespace: String,
    val odmTaskQueue: String,
    val odmWorkflowType: String,
    val odmWorkflowId: String,
    val odmRunId: String? = null,
    val ackStatus: AckStatus = AckStatus.PENDING,
    val rawAck: JsonNode? = null,
    val deviationId: String? = null,
    val errors: JsonNode? = null,
    val failureType: String? = null,
    val failureMessage: String? = null,
    val events: List<StubEvent> = emptyList(),
    val startedAtMillis: Long,
    val completedAtMillis: Long? = null,
)
