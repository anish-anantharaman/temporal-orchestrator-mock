package com.example.demo

import com.example.demo.workflow.AckStatus
import com.example.demo.workflow.OrderState
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class RunLifecycleTest {
    private var harness: StubHarness? = null

    @AfterEach
    fun tearDown() = harness?.close() ?: Unit

    private val body = """{"deviationDetail":{"orderDetail":{"orderNumber":"7"}},"category":"DELAY","level":"HIGH"}"""

    @Test
    fun `without a worker on the ODM queue the run keeps waiting`() {
        val h = StubHarness(odmWorker = false).also { harness = it }
        val id = h.postAndGetWorkflowId(body)

        val state = h.stateOnceChildStarted(id)

        assertNotNull(state.odmRunId, "W1 should have been placed on the queue")
        assertEquals(AckStatus.PENDING, state.ackStatus)
        assertEquals(OrderState.NEW, state.orderState)
        assertNull(state.completedAtMillis)
        assertEquals(0, FakeOdm.calls.size)
    }

    @Test
    fun `without a worker the run times out only when a timeout is configured`() {
        val h = StubHarness(odmWorker = false) {
            it.copy(odm = it.odm.copy(childOptions = it.odm.childOptions.copy(workflowExecutionTimeout = Duration.ofSeconds(2))))
        }.also { harness = it }
        val id = h.postAndGetWorkflowId(body)

        h.awaitCompletion(id)

        assertEquals(OrderState.INTAKE_FAILED, h.state(id).orderState)
    }

    @Test
    fun `posting the same deviation twice uses the same W1 workflow id both times`() {
        val h = StubHarness().also { harness = it }
        FakeOdm.behavior = W1Behavior.Reply(h.json("""{"status":"ACCEPTED"}"""))

        val ids = List(2) { h.postAndGetWorkflowId(body).also { id -> h.awaitCompletion(id) } }

        assertEquals(listOf(OrderState.DEVIATION_HOLD, OrderState.DEVIATION_HOLD), ids.map { h.state(it).orderState })
        assertEquals(2, FakeOdm.calls.size)
        assertEquals(1, FakeOdm.calls.map { it.workflowId }.toSet().size)
    }
}
