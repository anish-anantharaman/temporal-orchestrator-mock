package com.example.demo.service

import com.example.demo.config.PayloadProperties
import com.example.demo.support.JsonDeepMerge
import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode

/** The only checks the stub makes: within the size limit and a JSON object. Real validation is ODM's job. */
class PayloadPreparer(
    private val properties: PayloadProperties,
    private val template: PayloadTemplate,
    mapper: ObjectMapper,
) {
    private val reader = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)

    fun prepare(rawBody: ByteArray): ObjectNode {
        if (rawBody.size > properties.maxSizeBytes) throw PayloadTooLargeException(rawBody.size, properties.maxSizeBytes)
        val body = parse(rawBody)
        return template.node?.let { JsonDeepMerge.merge(it, body) } ?: body
    }

    private fun parse(rawBody: ByteArray): ObjectNode {
        val tree = try {
            reader.readTree(rawBody)
        } catch (e: JsonProcessingException) {
            throw InvalidPayloadException("Request body is not valid JSON")
        }
        return tree as? ObjectNode ?: throw InvalidPayloadException("Request body must be a JSON object")
    }
}
