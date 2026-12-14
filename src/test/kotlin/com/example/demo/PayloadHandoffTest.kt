package com.example.demo

import com.example.demo.config.ChildOptionsProperties
import com.example.demo.config.EnvelopeProperties
import com.example.demo.config.WorkflowIdReuseOption
import com.example.demo.config.OrchestratorIdMode
import com.example.demo.config.OrchestratorIdProperties
import com.example.demo.config.PathProperties
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PayloadHandoffTest {
    private var harness: StubHarness? = null

    @AfterEach
    fun tearDown() = harness?.close() ?: Unit

    private fun start(configure: (Settings) -> Settings = { it }) = StubHarness(configure = configure).also { harness = it }

    private fun StubHarness.submit(body: String): String =
        postAndGetWorkflowId(body).also { awaitCompletion(it) }

    private val complexBody = """
        {"deviationDetail":{"orderDetail":{"orderNumber":"ORD-1"}},"category":"DELAY","level":"HIGH",
         "nested":{"list":[1,2,{"deep":null}],"price":10.50},
         "unicode":"héllo 日本語 🚀","emptyObject":{},"emptyArray":[],"nothing":null}
    """.trimIndent()

    @Test
    fun `minimal payload reaches W1 on the configured queue with fallback ids`() {
        val h = start()
        val id = h.submit("""{ "abc": "def" }""")

        val call = FakeOdm.calls.single()
        assertEquals(h.settings.odm.workflowType, call.workflowType)
        assertEquals(h.settings.odm.taskQueue, call.taskQueue)
        assertEquals("def", call.input!!.get("abc").asText())
        assertTrue(Regex("odm-$UUID-$SHA256-started-intake").matches(call.workflowId), call.workflowId)
        assertTrue(Regex("om-order-$UUID-$UUID").matches(id), id)
    }

    @Test
    fun `W1 receives the request body as an identical JSON tree plus the orchestrator id field`() {
        val h = start()
        val id = h.submit(complexBody)

        val expected = h.json(complexBody) as ObjectNode
        expected.put("orchestratorWorkflowId", id)
        assertEquals(expected, FakeOdm.calls.single().input)
    }

    @Test
    fun `mode NONE injects nothing`() {
        val h = start { it.copy(payload = it.payload.copy(orchestratorId = OrchestratorIdProperties(mode = OrchestratorIdMode.NONE))) }
        h.submit(complexBody)

        val input = FakeOdm.calls.single().input!!
        assertEquals(h.json(complexBody), input)
    }

    @Test
    fun `no deviation id is generated or added to the W1 payload`() {
        val h = start()
        h.submit("""{"deviationDetail":{"orderDetail":{"orderNumber":"A-1"}}}""")

        val call = FakeOdm.calls.single()
        assertFalse(call.input!!.has("deviationId"))
        assertEquals("odm-A-1-${sha256Hex("-----")}-started-intake", call.workflowId)
    }

    @Test
    fun `the same deviation always gets the same W1 workflow id and a different one gets another`() {
        val body = """{"deviationDetail":{"orderDetail":{"orderNumber":"1094574781"},"prodLineLevelDetails":[{"orderLineNo":7}],
            "cduDetails":[{"cduNo":""}],"consignmentDetails":[{"consignmentNo":""}],"paymentDetails":[]},"detectedOn":"2026-09-21T09:05:13+00:00"}"""
        val h = start { it.copy(odm = it.odm.copy(childOptions = ChildOptionsProperties(workflowIdReusePolicy = WorkflowIdReuseOption.ALLOW_DUPLICATE))) }
        h.submit(body)
        h.submit(body)
        h.submit(body.replace("09:05:13", "09:05:14"))

        val ids = FakeOdm.calls.map { it.workflowId }
        assertEquals("odm-1094574781-${sha256Hex("---" + "-7-2026-09-21T09:05:13+00:00")}-started-intake", ids[0])
        assertEquals(ids[0], ids[1])
        assertNotEquals(ids[0], ids[2])
    }

    @Test
    fun `FIELD mode keeps an existing value unless overwrite is on`() {
        val body = """{"orchestratorWorkflowId":"from-caller","deviationDetail":{"orderDetail":{"orderNumber":"1"}}}"""
        val keep = start()
        keep.submit(body)
        assertEquals("from-caller", FakeOdm.calls.single().input!!.get("orchestratorWorkflowId").asText())
        keep.close()

        val overwrite = start { it.copy(payload = it.payload.copy(orchestratorId = OrchestratorIdProperties(overwrite = true))) }
        val id = overwrite.submit(body)
        assertEquals(id, FakeOdm.calls.single().input!!.get("orchestratorWorkflowId").asText())
    }

    @Test
    fun `FIELD mode honours a nested pointer`() {
        val h = start { it.copy(payload = it.payload.copy(orchestratorId = OrchestratorIdProperties(pointer = "/meta/orchestrator/id"))) }
        val id = h.submit(complexBody)

        assertEquals(id, FakeOdm.calls.single().input!!.at("/meta/orchestrator/id").asText())
    }

    @Test
    fun `ENVELOPE mode wraps the untouched payload`() {
        val orchestratorId = OrchestratorIdProperties(
            mode = OrchestratorIdMode.ENVELOPE,
            envelope = EnvelopeProperties(idPointer = "/header/orchestratorId", payloadPointer = "/body"),
        )
        val h = start { it.copy(payload = it.payload.copy(orchestratorId = orchestratorId)) }
        val id = h.submit(complexBody)

        val input = FakeOdm.calls.single().input!!
        assertEquals(id, input.at("/header/orchestratorId").asText())
        assertEquals(h.json(complexBody), input.get("body"))
    }

    @Test
    fun `payload template is deep merged under the request body`(@TempDir dir: Path) {
        val template = dir.resolve("base.json")
        Files.writeString(template, """{"source":"stub","nested":{"keep":1,"override":"template"}}""")
        val h = start { it.copy(payload = it.payload.copy(template = template.toString())) }
        h.submit("""{"nested":{"override":"request"},"abc":"def"}""")

        val input = FakeOdm.calls.single().input!!
        assertEquals("stub", input.get("source").asText())
        assertEquals(1, input.at("/nested/keep").asInt())
        assertEquals("request", input.at("/nested/override").asText())
        assertEquals("def", input.get("abc").asText())
    }

    @Test
    fun `W1 workflow id follows the template and configured pointers`() {
        val h = start {
            it.copy(
                odm = it.odm.copy(workflowIdTemplate = "intake-{order}-{kind}-{uuid}"),
                stub = it.stub.copy(workflowIdTemplate = "stub-{uuid}"),
                payload = it.payload.copy(
                    paths = mapOf(
                        "order" to PathProperties("/data/id"),
                        "kind" to PathProperties("/data/kind", fallback = "UNKNOWN_KIND"),
                    ),
                ),
            )
        }
        h.submit("""{"data":{"id":"A-7"}}""")

        assertTrue(Regex("intake-A-7-UNKNOWN_KIND-$UUID").matches(FakeOdm.calls.single().workflowId), FakeOdm.calls.single().workflowId)
    }

    @Test
    fun `missing pointers fall back to a uuid or the configured constant`() {
        val h = start {
            it.copy(payload = it.payload.copy(paths = it.payload.paths + ("level" to PathProperties("/level", "NA"))))
        }
        h.submit("""{"deviationDetail":{"orderDetail":{"orderNumber":"O-9"}}}""")

        assertTrue(Regex("odm-O-9-$SHA256-started-intake").matches(FakeOdm.calls.single().workflowId), FakeOdm.calls.single().workflowId)
    }

    @Test
    fun `type name and queue changes in config change where W1 is started`() {
        val h = start { it.copy(odm = it.odm.copy(workflowType = "OtherIntake", taskQueue = "other-queue")) }
        h.submit("""{"abc":"def"}""")

        val call = FakeOdm.calls.single()
        assertEquals("OtherIntake", call.workflowType)
        assertEquals("other-queue", call.taskQueue)
    }

    private companion object {
        const val SHA256 = "[0-9a-f]{64}"
        const val UUID = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
    }
}
