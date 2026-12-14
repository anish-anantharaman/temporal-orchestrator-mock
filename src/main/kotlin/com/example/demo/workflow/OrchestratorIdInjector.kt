package com.example.demo.workflow

import com.example.demo.config.OrchestratorIdMode
import com.example.demo.config.OrchestratorIdProperties
import com.example.demo.support.JsonPointers
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import com.fasterxml.jackson.databind.node.ObjectNode

/** Puts the orchestrator's workflow ID into the document handed to ODM, as configured. */
class OrchestratorIdInjector(private val config: OrchestratorIdProperties) {

    fun inject(payload: ObjectNode, orchestratorWorkflowId: String): ObjectNode = when (config.mode) {
        OrchestratorIdMode.NONE -> payload.deepCopy()
        OrchestratorIdMode.FIELD -> injectField(payload, orchestratorWorkflowId)
        OrchestratorIdMode.ENVELOPE -> wrapInEnvelope(payload, orchestratorWorkflowId)
    }

    private fun injectField(payload: ObjectNode, id: String): ObjectNode {
        val copy = payload.deepCopy()
        if (config.overwrite || !JsonPointers.exists(copy, config.pointer)) {
            JsonPointers.set(copy, config.pointer, JsonNodeFactory.instance.textNode(id))
        }
        return copy
    }

    private fun wrapInEnvelope(payload: ObjectNode, id: String): ObjectNode {
        val envelope = JsonNodeFactory.instance.objectNode()
        JsonPointers.set(envelope, config.envelope.payloadPointer, payload.deepCopy())
        JsonPointers.set(envelope, config.envelope.idPointer, JsonNodeFactory.instance.textNode(id))
        return envelope
    }
}
