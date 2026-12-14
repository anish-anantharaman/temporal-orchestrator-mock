package com.example.demo.api

import com.fasterxml.jackson.annotation.JsonInclude

/** Used for both 202 (ids only, `ackStatus` PENDING when waiting timed out) and 200 (ids plus the ACK). */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class DeviationResponse(
    val orchestratorWorkflowId: String,
    val orchestratorRunId: String,
    val odmWorkflowId: String,
    val odmTaskQueue: String,
    val namespace: String,
    val ackStatus: String? = null,
    val deviationId: String? = null,
    val errors: Any? = null,
    val rawAck: Any? = null,
    val orderState: String? = null,
    val failureType: String? = null,
    val failureMessage: String? = null,
)

data class ErrorResponse(val error: String)
