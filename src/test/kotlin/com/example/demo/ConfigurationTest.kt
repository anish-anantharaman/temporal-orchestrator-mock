package com.example.demo

import com.example.demo.config.ApiProperties
import com.example.demo.config.ConfigConsistency
import com.example.demo.config.ConfigValidation
import com.example.demo.config.OdmIntakeProperties
import com.example.demo.config.OrchestratorIdMode
import com.example.demo.config.ParentClosePolicyOption
import com.example.demo.config.PathProperties
import com.example.demo.config.PayloadProperties
import com.example.demo.config.ResponseMode
import com.example.demo.config.ResultProperties
import com.example.demo.config.StubProperties
import com.example.demo.config.TemporalProperties
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigurationTest {

    @Configuration
    @EnableConfigurationProperties(
        ApiProperties::class, TemporalProperties::class, OdmIntakeProperties::class,
        PayloadProperties::class, ResultProperties::class, StubProperties::class,
    )
    class PropertiesOnly

    private val runner = ApplicationContextRunner().withUserConfiguration(PropertiesOnly::class.java)

    private fun problems(
        odm: OdmIntakeProperties = OdmIntakeProperties(),
        payload: PayloadProperties = PayloadProperties(),
        stub: StubProperties = StubProperties(),
        temporal: TemporalProperties = TemporalProperties(),
        api: ApiProperties = ApiProperties(),
    ) = ConfigConsistency(api, temporal, odm, payload, ResultProperties(), stub).problems()

    @Test
    fun `defaults match the documented ones`() {
        runner.run { ctx ->
            val api = ctx.getBean(ApiProperties::class.java)
            assertEquals("/deviations", api.path)
            assertEquals(ResponseMode.ASYNC, api.responseMode)
            assertEquals(Duration.ofSeconds(10), api.ackWaitTimeout)
            val odm = ctx.getBean(OdmIntakeProperties::class.java)
            assertEquals("DeviationIntakeWorkflow", odm.workflowType)
            assertEquals("om", odm.namespace)
            assertEquals("odm-intake-task-queue", odm.taskQueue)
            assertEquals("odm-{orderId}-{deviationKey}-{deviationStatus}-intake", odm.workflowIdTemplate)
            assertNull(odm.childOptions.workflowExecutionTimeout)
            assertNull(odm.childOptions.retry)
            val payload = ctx.getBean(PayloadProperties::class.java)
            assertEquals(OrchestratorIdMode.FIELD, payload.orchestratorId.mode)
            assertEquals(1_048_576, payload.maxSizeBytes)
            assertEquals("om-order-{orderId}-{uuid}", ctx.getBean(StubProperties::class.java).workflowIdTemplate)
        }
    }

    @Test
    fun `values bind from properties and environment style names`() {
        runner.withPropertyValues(
            "api.response-mode=WAIT_FOR_ACK",
            "api.ack-wait-timeout=3s",
            "odm.intake.task-queue=q2",
            "odm.intake.child-options.workflow-execution-timeout=2m",
            "odm.intake.child-options.parent-close-policy=ABANDON",
            "odm.intake.child-options.retry.maximum-attempts=3",
            "odm.intake.child-options.retry.non-retryable-types=Fatal,Bad",
            "payload.paths.orderId.pointer=/order/id",
            "payload.paths.orderId.fallback=NO_ORDER",
        ).run { ctx ->
            assertEquals(ResponseMode.WAIT_FOR_ACK, ctx.getBean(ApiProperties::class.java).responseMode)
            assertEquals(Duration.ofSeconds(3), ctx.getBean(ApiProperties::class.java).ackWaitTimeout)
            val odm = ctx.getBean(OdmIntakeProperties::class.java)
            assertEquals("q2", odm.taskQueue)
            assertEquals(Duration.ofMinutes(2), odm.childOptions.workflowExecutionTimeout)
            assertEquals(ParentClosePolicyOption.ABANDON, odm.childOptions.parentClosePolicy)
            assertEquals(listOf("Fatal", "Bad"), odm.childOptions.retry!!.nonRetryableTypes)
            assertEquals(PathProperties("/order/id", "NO_ORDER"), ctx.getBean(PayloadProperties::class.java).paths["orderId"])
        }
    }

    @Test
    fun `invalid values stop the application from starting`() {
        listOf(
            "api.path=no-leading-slash",
            "payload.max-size-bytes=0",
            "odm.intake.task-queue=",
            "api.response-mode=SOMETIMES",
        ).forEach { property ->
            runner.withPropertyValues(property).run { ctx -> assertNotNull(ctx.startupFailure, property) }
        }
    }

    @Test
    fun `the default configuration is consistent`() {
        assertEquals(emptyList(), problems())
    }

    @Test
    fun `an undefined template placeholder is reported`() {
        val found = problems(odm = OdmIntakeProperties(workflowIdTemplate = "x-{missing}-{orderId}"))
        assertEquals(1, found.size)
        assertTrue("{missing}" in found.single())
    }

    @Test
    fun `invalid pointers, durations and tls pairs are all reported together`() {
        val found = problems(
            payload = PayloadProperties(paths = mapOf("orderId" to PathProperties("orderId"))),
            api = ApiProperties(ackWaitTimeout = Duration.ZERO),
            temporal = TemporalProperties(tls = com.example.demo.config.TlsProperties(enabled = true, clientCertPath = "cert.pem")),
            odm = OdmIntakeProperties(workflowIdTemplate = "{orderId}"),
            stub = StubProperties(workflowIdTemplate = "{orderId}"),
        )
        assertEquals(3, found.size, found.toString())
    }

    @Test
    fun `startup validation fails fast with every problem listed`() {
        val e = assertFailsWith<IllegalStateException> { ConfigValidation(listOf("first", "second")) }
        assertTrue("first" in e.message!! && "second" in e.message!!)
    }
}
