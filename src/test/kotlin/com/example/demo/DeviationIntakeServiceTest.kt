package com.example.demo

import com.example.demo.config.ApiProperties
import com.example.demo.config.JsonConfig
import com.example.demo.config.OdmIntakeProperties
import com.example.demo.config.PayloadProperties
import com.example.demo.config.ResponseMode
import com.example.demo.config.ResultProperties
import com.example.demo.config.StubProperties
import com.example.demo.service.DeviationIntakeService
import com.example.demo.service.PayloadPreparer
import com.example.demo.service.PayloadTemplate
import com.example.demo.service.RunPlanner
import com.example.demo.service.StubWorkflowLauncher
import com.example.demo.service.TemporalUnavailableException
import com.example.demo.support.IdTemplateResolver
import com.example.demo.workflow.StubRunInput
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeviationIntakeServiceTest {
    private val mapper = JsonConfig().temporalObjectMapper()
    private val launcher = mock(StubWorkflowLauncher::class.java)
    private val body = """{"deviationDetail":{"orderDetail":{"orderNumber":"5"}}}""".toByteArray()

    private fun service(mode: ResponseMode): DeviationIntakeService {
        val odm = OdmIntakeProperties()
        val payload = PayloadProperties()
        val planner = RunPlanner(odm, payload, ResultProperties(), StubProperties(), IdTemplateResolver(payload.paths) { "uuid" })
        return DeviationIntakeService(
            ApiProperties(responseMode = mode, ackWaitTimeout = Duration.ofSeconds(1)), odm,
            PayloadPreparer(payload, PayloadTemplate(null), mapper), planner, launcher, mapper,
        )
    }

    @Test
    fun `ASYNC starts the run and does not wait`() {
        `when`(launcher.start(anyString(), anyNonNull(StubRunInput::class.java))).thenReturn("run-1")

        val result = service(ResponseMode.ASYNC).submit(body)

        assertFalse(result.acknowledged)
        assertEquals("om-order-5-uuid", result.response.orchestratorWorkflowId)
        assertTrue(Regex("odm-5-[0-9a-f]{64}-started-intake").matches(result.response.odmWorkflowId), result.response.odmWorkflowId)
        assertEquals("run-1", result.response.orchestratorRunId)
        verify(launcher, never()).awaitCompletion(anyString(), anyNonNull(Duration::class.java))
    }

    @Test
    fun `WAIT_FOR_ACK that times out answers PENDING and never queries the state`() {
        `when`(launcher.start(anyString(), anyNonNull(StubRunInput::class.java))).thenReturn("run-1")
        `when`(launcher.awaitCompletion(anyString(), anyNonNull(Duration::class.java))).thenReturn(false)

        val result = service(ResponseMode.WAIT_FOR_ACK).submit(body)

        assertFalse(result.acknowledged)
        assertEquals("PENDING", result.response.ackStatus)
        verify(launcher, never()).queryState(anyString())
    }

    @Test
    fun `a Temporal failure while starting propagates as unavailable`() {
        `when`(launcher.start(anyString(), anyNonNull(StubRunInput::class.java))).thenThrow(TemporalUnavailableException(RuntimeException()))

        assertFailsWith<TemporalUnavailableException> { service(ResponseMode.ASYNC).submit(body) }
    }
}
