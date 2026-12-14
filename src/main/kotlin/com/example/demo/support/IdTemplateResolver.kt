package com.example.demo.support

import com.example.demo.config.PathProperties
import com.fasterxml.jackson.databind.JsonNode

/**
 * Fills `{placeholder}` templates from a payload using configured JSON pointers.
 *
 * [uuidSupplier] is injected so callers choose the source of randomness (a workflow would pass `Workflow.randomUUID`).
 */
class IdTemplateResolver(
    private val paths: Map<String, PathProperties>,
    private val uuidSupplier: () -> String,
) {

    /**
     * One context per request: each placeholder resolves once, so fallback UUIDs are consistent across templates.
     * [fixedValues] are placeholders the caller already knows (e.g. a generated deviation ID); they win over the payload.
     */
    fun contextFor(payload: JsonNode, fixedValues: Map<String, String> = emptyMap()): Context = Context(payload, fixedValues)

    inner class Context internal constructor(private val payload: JsonNode, fixedValues: Map<String, String>) {
        private val resolved = fixedValues.toMutableMap()

        fun fill(template: String): String =
            PLACEHOLDER.replace(template) { match -> resolved.getOrPut(match.groupValues[1]) { valueOf(match.groupValues[1]) } }

        private fun valueOf(key: String): String {
            val path = paths[key] ?: return if (key == UUID_KEY) uuidSupplier() else error("No payload.paths entry for placeholder {$key}")
            return JsonPointers.readScalar(payload, path.pointer) ?: fallbackFor(path)
        }

        private fun fallbackFor(path: PathProperties): String =
            if (path.fallback == PathProperties.UUID_FALLBACK) uuidSupplier() else path.fallback
    }

    companion object {
        /** Reserved placeholder that always resolves to a fresh UUID unless overridden in `payload.paths`. */
        const val UUID_KEY = "uuid"
        private val PLACEHOLDER = Regex("\\{([^{}]+)}")

        fun placeholdersIn(template: String): Set<String> =
            PLACEHOLDER.findAll(template).map { it.groupValues[1] }.toSet()
    }
}
