package com.example.demo

import com.example.demo.config.UniqueKeyProperties
import com.example.demo.support.DeviationKeyHasher
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

class DeviationKeyHasherTest {
    private val hasher = DeviationKeyHasher(UniqueKeyProperties().fields)
    private val mapper = ObjectMapper()

    private fun json(text: String) = mapper.readTree(text)

    private val payload = json(
        """{"detectedOn":"2026-09-21T09:05:13+00:00","deviationDetail":{
            "prodLineLevelDetails":[{"orderLineNo":7}],"cduDetails":[{"cduNo":""}],
            "consignmentDetails":[{"consignmentNo":""}],"paymentDetails":[]}}""",
    )

    @Test
    fun `fields that are absent or empty keep their slot as an empty value`() {
        assertEquals("----7-2026-09-21T09:05:13+00:00", hasher.uniqueCombination(payload))
    }

    @Test
    fun `the key is the lowercase SHA-256 of the combination`() {
        assertEquals(sha256Hex("----7-2026-09-21T09:05:13+00:00"), hasher.hashOf(payload))
    }

    @Test
    fun `present values are used exactly as in the payload`() {
        val full = json(
            """{"detectedOn":"2026-09-21T09:05:13+00:00","deviationDetail":{"deliveryId":"D1",
                "paymentDetails":[{"paymentId":"P1"}],"cduDetails":[{"cduNo":"C1"}],
                "consignmentDetails":[{"consignmentNo":"K1"}],"prodLineLevelDetails":[{"orderLineNo":"07"}]}}""",
        )
        assertEquals("D1-P1-C1-K1-07-2026-09-21T09:05:13+00:00", hasher.uniqueCombination(full))
    }

    @Test
    fun `the same value in a different slot gives a different key`() {
        val inCdu = json("""{"deviationDetail":{"cduDetails":[{"cduNo":"X"}]}}""")
        val inConsignment = json("""{"deviationDetail":{"consignmentDetails":[{"consignmentNo":"X"}]}}""")
        assertNotEquals(hasher.hashOf(inCdu), hasher.hashOf(inConsignment))
    }

    @Test
    fun `an object or null where a scalar is expected counts as empty`() {
        assertEquals("-----", hasher.uniqueCombination(json("""{"detectedOn":null,"deviationDetail":{"deliveryId":{"a":1}}}""")))
    }
}
