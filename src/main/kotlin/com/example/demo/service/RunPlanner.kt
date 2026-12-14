package com.example.demo.service

import com.example.demo.config.OdmIntakeProperties
import com.example.demo.config.PayloadProperties
import com.example.demo.config.ResultProperties
import com.example.demo.config.StubProperties
import com.example.demo.support.DeviationKeyHasher
import com.example.demo.support.IdTemplateResolver
import com.example.demo.workflow.StubRunConfig
import com.example.demo.workflow.StubRunInput
import com.fasterxml.jackson.databind.node.ObjectNode

data class RunPlan(val orchestratorWorkflowId: String, val input: StubRunInput) {
    val odmWorkflowId: String get() = input.config.odmWorkflowId
}

/** Resolves all configuration into the immutable snapshot a single run needs. */
class RunPlanner(
    private val odm: OdmIntakeProperties,
    private val payload: PayloadProperties,
    private val result: ResultProperties,
    private val stub: StubProperties,
    private val idResolver: IdTemplateResolver,
) {
    private val deviationKeys = DeviationKeyHasher(payload.uniqueKey.fields)

    fun plan(request: ObjectNode): RunPlan {
        val ids = idResolver.contextFor(
            request,
            mapOf(
                DEVIATION_KEY_KEY to deviationKeys.hashOf(request),
                DEVIATION_STATUS_KEY to DEVIATION_STATUS_STARTED,
            ),
        )
        val orchestratorWorkflowId = ids.fill(stub.workflowIdTemplate)
        val config = StubRunConfig(
            workflowType = odm.workflowType,
            namespace = odm.namespace,
            taskQueue = odm.taskQueue,
            odmWorkflowId = ids.fill(odm.workflowIdTemplate),
            childOptions = odm.childOptions,
            orchestratorId = payload.orchestratorId,
            result = result,
        )
        return RunPlan(orchestratorWorkflowId, StubRunInput(request, config))
    }

    companion object {
        /** Placeholders the planner fills itself, usable in the workflow-ID templates alongside `payload.paths` keys. */
        const val DEVIATION_KEY_KEY = "deviationKey"
        const val DEVIATION_STATUS_KEY = "deviationStatus"
        val RESERVED_PLACEHOLDERS = setOf(DEVIATION_KEY_KEY, DEVIATION_STATUS_KEY)

        /** The only status this mock ever starts W1 with. */
        const val DEVIATION_STATUS_STARTED = "started"
    }
}
