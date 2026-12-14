package com.example.demo.support

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode

object JsonDeepMerge {

    /** Returns a new object: [base] with [overlay] merged on top. Objects merge recursively; everything else is replaced. */
    fun merge(base: ObjectNode, overlay: ObjectNode): ObjectNode {
        val merged = base.deepCopy()
        overlay.properties().forEach { (name, value) ->
            val existing = merged.get(name)
            merged.set<JsonNode>(
                name,
                if (existing is ObjectNode && value is ObjectNode) merge(existing, value) else value.deepCopy<JsonNode>(),
            )
        }
        return merged
    }
}
