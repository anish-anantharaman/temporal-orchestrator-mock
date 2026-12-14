package com.example.demo.config

import com.example.demo.service.RunPlanner
import com.example.demo.support.IdTemplateResolver
import com.example.demo.support.JsonPointers
import java.time.Duration

/** Cross-field checks that annotations cannot express. Returns every problem found, not just the first. */
class ConfigConsistency(
    private val api: ApiProperties,
    private val temporal: TemporalProperties,
    private val odm: OdmIntakeProperties,
    private val payload: PayloadProperties,
    private val result: ResultProperties,
    private val stub: StubProperties,
) {

    fun problems(): List<String> =
        templateProblems() + pointerProblems() + durationProblems() + retryProblems() + tlsProblems()

    private fun templateProblems(): List<String> {
        val known = payload.paths.keys + IdTemplateResolver.UUID_KEY + RunPlanner.RESERVED_PLACEHOLDERS
        return mapOf("odm.intake.workflowIdTemplate" to odm.workflowIdTemplate, "stub.workflowIdTemplate" to stub.workflowIdTemplate)
            .flatMap { (name, template) ->
                (IdTemplateResolver.placeholdersIn(template) - known).map { "$name uses {$it} but neither payload.paths.$it nor a reserved placeholder defines it" }
            }
    }

    private fun pointerProblems(): List<String> {
        val pointers = payload.paths.mapKeys { "payload.paths.${it.key}.pointer" }.mapValues { it.value.pointer } +
            payload.uniqueKey.fields.withIndex().associate { "payload.uniqueKey.fields[${it.index}]" to it.value } +
            mapOf(
                "payload.orchestratorId.pointer" to payload.orchestratorId.pointer,
                "payload.orchestratorId.envelope.idPointer" to payload.orchestratorId.envelope.idPointer,
                "payload.orchestratorId.envelope.payloadPointer" to payload.orchestratorId.envelope.payloadPointer,
                "result.paths.status" to result.paths.status,
                "result.paths.deviationId" to result.paths.deviationId,
                "result.paths.errors" to result.paths.errors,
            )
        return pointers.filterValues { !JsonPointers.isValid(it) }.map { "${it.key} '${it.value}' is not a valid JSON Pointer" } +
            envelopeProblems()
    }

    private fun envelopeProblems(): List<String> {
        val envelope = payload.orchestratorId.envelope
        val bothSet = envelope.idPointer.isNotEmpty() && envelope.payloadPointer.isNotEmpty()
        return if (bothSet && envelope.idPointer == envelope.payloadPointer) {
            listOf("payload.orchestratorId.envelope idPointer and payloadPointer must differ")
        } else emptyList()
    }

    private fun durationProblems(): List<String> {
        val child = odm.childOptions
        val durations = mapOf(
            "api.ackWaitTimeout" to api.ackWaitTimeout,
            "temporal.requestTimeout" to temporal.requestTimeout,
            "odm.intake.childOptions.workflowExecutionTimeout" to child.workflowExecutionTimeout,
            "odm.intake.childOptions.workflowRunTimeout" to child.workflowRunTimeout,
            "odm.intake.childOptions.workflowTaskTimeout" to child.workflowTaskTimeout,
            "odm.intake.childOptions.retry.initialInterval" to child.retry?.initialInterval,
            "odm.intake.childOptions.retry.maximumInterval" to child.retry?.maximumInterval,
        )
        return durations.filterValues { it != null && !(it as Duration).isPositive }.map { "${it.key} must be positive" }
    }

    private fun retryProblems(): List<String> =
        odm.childOptions.retry?.backoffCoefficient?.takeIf { it < 1.0 }
            ?.let { listOf("odm.intake.childOptions.retry.backoffCoefficient must be >= 1") } ?: emptyList()

    private fun tlsProblems(): List<String> {
        val tls = temporal.tls
        return if ((tls.clientCertPath == null) != (tls.clientKeyPath == null)) {
            listOf("temporal.tls.clientCertPath and temporal.tls.clientKeyPath must be set together")
        } else emptyList()
    }
}
