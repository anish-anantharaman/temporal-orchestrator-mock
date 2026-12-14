package com.example.demo.config

import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated

enum class OrchestratorIdMode { NONE, FIELD, ENVELOPE }

/** A JSON Pointer for a template placeholder plus what to use when the payload has no scalar there. */
data class PathProperties(
    val pointer: String,
    /** [UUID_FALLBACK] for a random UUID, or any other string as a constant. */
    val fallback: String = UUID_FALLBACK,
) {
    companion object {
        const val UUID_FALLBACK = "UUID"
    }
}

/** ENVELOPE mode builds `{ <idPointer>: <orchestratorWorkflowId>, <payloadPointer>: <original payload> }`. */
data class EnvelopeProperties(
    @field:NotBlank val idPointer: String = "/orchestratorWorkflowId",
    @field:NotBlank val payloadPointer: String = "/payload",
)

data class OrchestratorIdProperties(
    val mode: OrchestratorIdMode = OrchestratorIdMode.FIELD,
    @field:NotBlank val pointer: String = "/orchestratorWorkflowId",
    val overwrite: Boolean = false,
    @field:Valid val envelope: EnvelopeProperties = EnvelopeProperties(),
)

/**
 * The fields that identify a deviation, in hashing order. Their SHA-256 becomes the `{deviationKey}` placeholder.
 * A pointer that finds nothing contributes an empty value (its slot is kept).
 */
data class UniqueKeyProperties(
    val fields: List<String> = listOf(
        "/deviationDetail/deliveryId",
        "/deviationDetail/paymentDetails/0/paymentId",
        "/deviationDetail/cduDetails/0/cduNo",
        "/deviationDetail/consignmentDetails/0/consignmentNo",
        "/deviationDetail/prodLineLevelDetails/0/orderLineNo",
        "/detectedOn",
    ),
)

@ConfigurationProperties("payload")
@Validated
data class PayloadProperties(
    /** Keyed by the placeholder name used in the workflow-ID templates. Overriding the map replaces all defaults. */
    val paths: Map<String, PathProperties> = mapOf(
        "orderId" to PathProperties("/deviationDetail/orderDetail/orderNumber"),
        "category" to PathProperties("/category"),
        "level" to PathProperties("/level"),
    ),
    @field:Valid val orchestratorId: OrchestratorIdProperties = OrchestratorIdProperties(),
    @field:Valid val uniqueKey: UniqueKeyProperties = UniqueKeyProperties(),
    /** Optional base JSON file, deep-merged under the request body. */
    val template: String? = null,
    @field:Min(1) val maxSizeBytes: Long = 1_048_576,
)
