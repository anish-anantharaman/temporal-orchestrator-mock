package com.example.demo

import com.example.demo.config.ResponseMode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Duration

class DeviationEndpointTest {
    private var harness: StubHarness? = null

    @AfterEach
    fun tearDown() = harness?.close() ?: Unit

    private fun start(
        mode: ResponseMode = ResponseMode.ASYNC,
        odmWorker: Boolean = true,
        temporalReachable: Boolean = true,
        timeSkipping: Boolean = true,
        configure: (Settings) -> Settings = { it },
    ) = StubHarness(odmWorker, temporalReachable, timeSkipping) {
        configure(it.copy(api = it.api.copy(responseMode = mode, ackWaitTimeout = Duration.ofMillis(500))))
    }.also { harness = it }

    @Test
    fun `ASYNC returns 202 with the identifiers`() {
        val h = start()
        h.post("""{ "abc": "def" }""")
            .andExpect(status().isAccepted)
            .andExpect(jsonPath("$.orchestratorWorkflowId").exists())
            .andExpect(jsonPath("$.orchestratorRunId").exists())
            .andExpect(jsonPath("$.odmWorkflowId").exists())
            .andExpect(jsonPath("$.odmTaskQueue").value(h.settings.odm.taskQueue))
            .andExpect(jsonPath("$.namespace").value(h.settings.odm.namespace))
            .andExpect(jsonPath("$.ackStatus").doesNotExist())
    }

    @Test
    fun `WAIT_FOR_ACK returns 200 with the ACK`() {
        val h = start(ResponseMode.WAIT_FOR_ACK)
        FakeOdm.behavior = W1Behavior.Reply(h.json("""{"status":"ACCEPTED","deviationId":"DEV-9"}"""))

        h.post("""{"deviationDetail":{"orderDetail":{"orderNumber":"1"}}}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.ackStatus").value("ACCEPTED"))
            .andExpect(jsonPath("$.deviationId").value("DEV-9"))
            .andExpect(jsonPath("$.orderState").value("DEVIATION_HOLD"))
            .andExpect(jsonPath("$.rawAck.status").value("ACCEPTED"))
    }

    @Test
    fun `WAIT_FOR_ACK returns the rejection errors`() {
        val h = start(ResponseMode.WAIT_FOR_ACK)
        FakeOdm.behavior = W1Behavior.Reply(h.json("""{"status":"REJECTED","errors":[{"code":"E1"}]}"""))

        h.post("""{"deviationDetail":{"orderDetail":{"orderNumber":"1"}}}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.ackStatus").value("REJECTED"))
            .andExpect(jsonPath("$.errors[0].code").value("E1"))
            .andExpect(jsonPath("$.orderState").value("NEW"))
    }

    @Test
    fun `WAIT_FOR_ACK returns 202 PENDING when W1 does not answer in time`() {
        // Real time: with time skipping the test server would jump past the wait and finish the run instead.
        val h = start(ResponseMode.WAIT_FOR_ACK, timeSkipping = false)
        FakeOdm.behavior = W1Behavior.Hang

        h.post("""{"deviationDetail":{"orderDetail":{"orderNumber":"1"}}}""")
            .andExpect(status().isAccepted)
            .andExpect(jsonPath("$.ackStatus").value("PENDING"))
            .andExpect(jsonPath("$.orchestratorWorkflowId").exists())
    }

    @Test
    fun `WAIT_FOR_ACK reports an intake failure`() {
        val h = start(ResponseMode.WAIT_FOR_ACK)
        FakeOdm.behavior = W1Behavior.Fail("boom")

        h.post("""{"deviationDetail":{"orderDetail":{"orderNumber":"1"}}}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.orderState").value("INTAKE_FAILED"))
            .andExpect(jsonPath("$.failureMessage").value("boom"))
    }

    @Test
    fun `bodies that are not JSON objects are rejected with 400`() {
        val h = start()
        listOf("""[1,2]""", "\"text\"", "42", "null", "{not json", """{"a":1} trailing""", "").forEach { body ->
            h.post(body).andExpect(status().isBadRequest)
        }
    }

    @Test
    fun `a body over the size limit is rejected with 413`() {
        val h = start { it.copy(payload = it.payload.copy(maxSizeBytes = 20)) }
        h.post("""{"abc":"a value that is longer than twenty bytes"}""").andExpect(status().isPayloadTooLarge)
        h.post("""{"a":"b"}""").andExpect(status().isAccepted)
    }

    @Test
    fun `a non-JSON content type is rejected`() {
        val h = start()
        h.mockMvc.perform(post("/deviations").contentType(MediaType.TEXT_PLAIN).content("{}"))
            .andExpect(status().isUnsupportedMediaType)
    }

    @Test
    fun `an unreachable Temporal gives 503 without leaking details`() {
        val h = start(temporalReachable = false)
        h.post("""{"abc":"def"}""")
            .andExpect(status().isServiceUnavailable)
            .andExpect(jsonPath("$.error").value("Temporal is unavailable"))
    }
}
