package com.example.demo.support

import com.fasterxml.jackson.core.JsonPointer
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode

/** Small helpers around RFC 6901 JSON Pointers. Pure and deterministic, so safe inside workflows. */
object JsonPointers {

    fun isValid(pointer: String): Boolean =
        runCatching { JsonPointer.compile(pointer) }.isSuccess

    /** The scalar at [pointer] as text, or null if missing, JSON null, or an object/array. */
    fun readScalar(root: JsonNode, pointer: String): String? {
        val node = root.at(pointer)
        return if (node.isValueNode && !node.isNull) node.asText() else null
    }

    /** The node at [pointer], or null if missing or JSON null. */
    fun readNode(root: JsonNode, pointer: String): JsonNode? =
        root.at(pointer).takeUnless { it.isMissingNode || it.isNull }

    fun exists(root: JsonNode, pointer: String): Boolean = !root.at(pointer).isMissingNode

    /** Sets [value] at [pointer], creating intermediate objects (and replacing non-object intermediates). */
    fun set(root: ObjectNode, pointer: String, value: JsonNode) {
        val segments = segmentsOf(pointer)
        require(segments.isNotEmpty()) { "Cannot set the document root via an empty pointer" }
        var current = root
        segments.dropLast(1).forEach { segment ->
            current = current.get(segment) as? ObjectNode ?: current.putObject(segment)
        }
        current.set<JsonNode>(segments.last(), value)
    }

    private fun segmentsOf(pointer: String): List<String> {
        val segments = mutableListOf<String>()
        var remaining = JsonPointer.compile(pointer)
        while (!remaining.matches()) {
            segments += remaining.matchingProperty
            remaining = remaining.tail()
        }
        return segments
    }
}
