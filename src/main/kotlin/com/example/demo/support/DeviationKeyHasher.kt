package com.example.demo.support

import com.fasterxml.jackson.databind.JsonNode
import org.slf4j.LoggerFactory
import java.security.MessageDigest

/**
 * Derives the deterministic, payload-based part of W1's workflow ID.
 *
 * The values at [pointers] are joined with `-` in the configured order and hashed with SHA-256 (lowercase hex).
 * A value that is missing, null or not a scalar counts as empty but keeps its slot, so `a--c` and `a-c-` never collide.
 * Values are used exactly as they appear in the payload.
 */
class DeviationKeyHasher(private val pointers: List<String>) {

    private val log = LoggerFactory.getLogger(DeviationKeyHasher::class.java)

    fun hashOf(payload: JsonNode): String {
        val combination = uniqueCombination(payload)
        log.info("Unique combination for deviationKey (before SHA-256): {}", combination)
        return sha256Hex(combination)
    }

    fun uniqueCombination(payload: JsonNode): String =
        pointers.joinToString(SEPARATOR) { JsonPointers.readScalar(payload, it).orEmpty() }

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private companion object {
        const val SEPARATOR = "-"
    }
}
