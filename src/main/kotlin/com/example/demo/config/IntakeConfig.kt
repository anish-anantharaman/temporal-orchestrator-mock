package com.example.demo.config

import com.example.demo.service.DeviationIntakeService
import com.example.demo.service.PayloadPreparer
import com.example.demo.service.PayloadTemplate
import com.example.demo.service.RunPlanner
import com.example.demo.service.StubWorkflowLauncher
import com.example.demo.support.IdTemplateResolver
import com.fasterxml.jackson.databind.ObjectMapper
import io.temporal.client.WorkflowClient
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.util.UUID

/** Wires the plain-Kotlin service collaborators. */
@Configuration(proxyBeanMethods = false)
class IntakeConfig {

    @Bean
    fun payloadTemplate(payload: PayloadProperties, temporalObjectMapper: ObjectMapper): PayloadTemplate =
        PayloadTemplate.load(payload.template, temporalObjectMapper)

    @Bean
    fun payloadPreparer(payload: PayloadProperties, template: PayloadTemplate, temporalObjectMapper: ObjectMapper) =
        PayloadPreparer(payload, template, temporalObjectMapper)

    @Bean
    fun runPlanner(
        odm: OdmIntakeProperties,
        payload: PayloadProperties,
        result: ResultProperties,
        stub: StubProperties,
    ) = RunPlanner(odm, payload, result, stub, IdTemplateResolver(payload.paths) { UUID.randomUUID().toString() })

    @Bean
    fun stubWorkflowLauncher(client: WorkflowClient, temporal: TemporalProperties) = StubWorkflowLauncher(client, temporal)

    @Bean
    fun deviationIntakeService(
        api: ApiProperties,
        odm: OdmIntakeProperties,
        preparer: PayloadPreparer,
        planner: RunPlanner,
        launcher: StubWorkflowLauncher,
        temporalObjectMapper: ObjectMapper,
    ) = DeviationIntakeService(api, odm, preparer, planner, launcher, temporalObjectMapper)

    @Bean
    fun configValidation(
        api: ApiProperties,
        temporal: TemporalProperties,
        odm: OdmIntakeProperties,
        payload: PayloadProperties,
        result: ResultProperties,
        stub: StubProperties,
    ) = ConfigValidation(ConfigConsistency(api, temporal, odm, payload, result, stub).problems())
}

/** Fails application startup when the configuration is inconsistent. */
class ConfigValidation(problems: List<String>) {
    init {
        check(problems.isEmpty()) { "Invalid configuration:\n - " + problems.joinToString("\n - ") }
    }
}
