package com.example.demo.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import java.nio.file.Files
import java.nio.file.Path

/** The optional base document merged under every request body. Loaded once at startup so a bad file fails fast. */
class PayloadTemplate(val node: ObjectNode?) {

    companion object {
        fun load(path: String?, mapper: ObjectMapper): PayloadTemplate {
            if (path.isNullOrBlank()) return PayloadTemplate(null)
            val file = Path.of(path)
            check(Files.isReadable(file)) { "payload.template '$path' is not a readable file" }
            val tree = mapper.readTree(Files.readAllBytes(file))
            check(tree is ObjectNode) { "payload.template '$path' must contain a JSON object" }
            return PayloadTemplate(tree)
        }
    }
}
