package com.example.demo

import com.example.demo.config.ResultPaths
import com.example.demo.config.UnknownAckPolicy
import com.example.demo.workflow.AckStatus
import com.example.demo.workflow.OrderState
import com.example.demo.workflow.StubEvent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AckHandlingTest {
    private var harness: StubHarness? = null

    @AfterEach
    fun tearDown() = harness?.close() ?: Unit

    private fun start(configure: (Settings) -> Settings = { it }) = StubHarness(configure = configure).also { harness = it }

    private fun StubHarness.runToCompletion(): com.example.demo.workflow.StubState {
        val id = postAndGetWorkflowId("""{"deviationDetail":{"orderDetail":{"orderNumber":"1"}},"category":"c","level":"l"}""")
        awaitCompletion(id)
        return state(id)
    }

    private fun reply(json: String) {
        FakeOdm.behavior = W1Behavior.Reply(harness!!.json(json))
    }

    @Test
    fun `ACCEPTED puts the order on DEVIATION_HOLD and records the simulated events`() {
        val h = start()
        reply("""{"status":"ACCEPTED","deviationId":"DEV-1"}""")
        val state = h.runToCompletion()

        assertEquals(OrderState.DEVIATION_HOLD, state.orderState)
        assertEquals(AckStatus.ACCEPTED, state.ackStatus)
        assertEquals("DEV-1", state.deviationId)
        assertEquals(
            listOf(StubEvent.ACK_FORWARDED_TO_OE_OEP, StubEvent.ORDER_VISIBILITY_DEVIATION_HOLD),
            state.events.map { it.type },
        )
        assertNotNull(state.odmRunId)
        assertNotNull(state.completedAtMillis)
    }

    @Test
    fun `REJECTED leaves the order state unchanged and records the errors`() {
        val h = start()
        reply("""{"status":"REJECTED","errors":[{"code":"E1"}]}""")
        val state = h.runToCompletion()

        assertEquals(OrderState.NEW, state.orderState)
        assertEquals(AckStatus.REJECTED, state.ackStatus)
        assertEquals("E1", state.errors!!.at("/0/code").asText())
        assertEquals(listOf(StubEvent.ACK_FORWARDED_TO_OE_OEP), state.events.map { it.type })
    }

    @Test
    fun `an unknown ACK follows onUnknown`() {
        val expectations = mapOf(
            UnknownAckPolicy.TREAT_AS_ACCEPTED to (OrderState.DEVIATION_HOLD to AckStatus.ACCEPTED),
            UnknownAckPolicy.TREAT_AS_REJECTED to (OrderState.NEW to AckStatus.REJECTED),
            UnknownAckPolicy.FAIL to (OrderState.INTAKE_FAILED to AckStatus.FAILED),
        )
        expectations.forEach { (policy, expected) ->
            start { it.copy(result = it.result.copy(onUnknown = policy)) }.use { h ->
                reply("""{"something":"else"}""")
                val state = h.runToCompletion()
                assertEquals(expected, state.orderState to state.ackStatus, "onUnknown=$policy")
                assertEquals("else", state.rawAck!!.get("something").asText())
            }
        }
    }

    @Test
    fun `a W1 that returns nothing counts as an unknown ACK`() {
        val h = start { it.copy(result = it.result.copy(onUnknown = UnknownAckPolicy.TREAT_AS_REJECTED)) }
        FakeOdm.behavior = W1Behavior.Reply(null)

        assertEquals(AckStatus.REJECTED, h.runToCompletion().ackStatus)
    }

    @Test
    fun `result pointers and values are configurable`() {
        val h = start {
            it.copy(
                result = it.result.copy(
                    paths = ResultPaths(status = "/outcome/state", deviationId = "/outcome/id", errors = "/problems"),
                    acceptedValue = "OK",
                ),
            )
        }
        reply("""{"outcome":{"state":"OK","id":"X-1"}}""")
        val state = h.runToCompletion()

        assertEquals(AckStatus.ACCEPTED, state.ackStatus)
        assertEquals("X-1", state.deviationId)
    }

    @Test
    fun `a failing W1 completes the run as INTAKE_FAILED with the failure recorded`() {
        val h = start()
        FakeOdm.behavior = W1Behavior.Fail("boom", "TestFailure")
        val state = h.runToCompletion()

        assertEquals(OrderState.INTAKE_FAILED, state.orderState)
        assertEquals(AckStatus.FAILED, state.ackStatus)
        assertEquals("TestFailure", state.failureType)
        assertEquals("boom", state.failureMessage)
        assertTrue(state.rawAck == null || state.rawAck!!.isNull)
    }

    @Test
    fun `a W1 that exceeds the configured execution timeout is INTAKE_FAILED`() {
        val h = start { it.copy(odm = it.odm.copy(childOptions = it.odm.childOptions.copy(workflowExecutionTimeout = Duration.ofMinutes(5)))) }
        FakeOdm.behavior = W1Behavior.Hang
        val state = h.runToCompletion()

        assertEquals(OrderState.INTAKE_FAILED, state.orderState)
        assertContains(state.failureType.orEmpty(), "Timeout")
    }

    @Test
    fun `the state keeps the payload as sent and the W1 identifiers`() {
        val h = start()
        reply("""{"status":"ACCEPTED"}""")
        val state = h.runToCompletion()

        assertEquals(h.json("""{"deviationDetail":{"orderDetail":{"orderNumber":"1"}},"category":"c","level":"l"}"""), state.payload)
        assertEquals("odm-1-${sha256Hex("-----")}-started-intake", state.odmWorkflowId)
        assertEquals(h.settings.odm.taskQueue, state.odmTaskQueue)
        assertTrue(state.odmInput!!.has("orchestratorWorkflowId"))
    }
}
