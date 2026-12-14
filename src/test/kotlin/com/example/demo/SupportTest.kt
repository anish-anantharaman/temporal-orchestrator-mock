package com.example.demo

import com.example.demo.config.PathProperties
import com.example.demo.support.IdTemplateResolver
import com.example.demo.support.JsonDeepMerge
import com.example.demo.support.JsonPointers
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SupportTest {
    private val mapper = ObjectMapper()
    private fun obj(json: String) = mapper.readTree(json) as ObjectNode

    @Test
    fun `scalars are read as text and containers and nulls are not`() {
        val doc = obj("""{"s":"x","n":5,"b":true,"o":{"a":1},"l":[1],"z":null}""")
        assertEquals("x", JsonPointers.readScalar(doc, "/s"))
        assertEquals("5", JsonPointers.readScalar(doc, "/n"))
        assertEquals("true", JsonPointers.readScalar(doc, "/b"))
        listOf("/o", "/l", "/z", "/missing").forEach { assertNull(JsonPointers.readScalar(doc, it), it) }
    }

    @Test
    fun `set creates intermediate objects and honours escaping`() {
        val doc = obj("{}")
        JsonPointers.set(doc, "/a/b~1c", mapper.getNodeFactory().textNode("v"))
        assertEquals(obj("""{"a":{"b/c":"v"}}"""), doc)
    }

    @Test
    fun `pointer validity`() {
        assertTrue(JsonPointers.isValid("/a/b"))
        assertTrue(JsonPointers.isValid(""))
        assertFalse(JsonPointers.isValid("a/b"))
    }

    @Test
    fun `deep merge lets the overlay win and replaces arrays`() {
        val merged = JsonDeepMerge.merge(obj("""{"a":{"x":1,"y":2},"l":[1,2]}"""), obj("""{"a":{"y":3},"l":[9]}"""))
        assertEquals(obj("""{"a":{"x":1,"y":3},"l":[9]}"""), merged)
    }

    @Test
    fun `a placeholder resolves once per context so templates agree`() {
        var counter = 0
        val resolver = IdTemplateResolver(mapOf("orderId" to PathProperties("/orderId"))) { "u${++counter}" }
        val context = resolver.contextFor(obj("{}"))
        assertEquals("a-u1-u1", context.fill("a-{orderId}-{orderId}"))
        assertEquals("u1", context.fill("{orderId}"))
    }
}
