package com.example.demo

import com.example.demo.api.ApiExceptionHandler
import com.example.demo.api.DeviationController
import com.example.demo.config.ApiProperties
import com.example.demo.config.JsonConfig
import com.example.demo.config.OdmIntakeProperties
import com.example.demo.config.PayloadProperties
import com.example.demo.config.ResultProperties
import com.example.demo.config.StubProperties
import com.example.demo.config.StubWorkflows
import com.example.demo.config.TemporalProperties
import com.example.demo.service.DeviationIntakeService
import com.example.demo.service.PayloadPreparer
import com.example.demo.service.PayloadTemplate
import com.example.demo.service.RunPlanner
import com.example.demo.service.StubWorkflowLauncher
import com.example.demo.support.IdTemplateResolver
import com.example.demo.workflow.StubRunResult
import com.example.demo.workflow.StubState
import com.fasterxml.jackson.databind.JsonNode
import io.temporal.client.WorkflowClient
import io.temporal.client.WorkflowClientOptions
import io.temporal.serviceclient.RpcRetryOptions
import io.temporal.serviceclient.WorkflowServiceStubs
import io.temporal.serviceclient.WorkflowServiceStubsOptions
import io.temporal.testing.TestEnvironmentOptions
import io.temporal.testing.TestWorkflowEnvironment
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Duration
import java.util.UUID

/** Every configuration group the stub reads. Tests change it with `copy`. */
data class Settings(
    val api: ApiProperties = ApiProperties(),
    val temporal: TemporalProperties = TemporalProperties(),
    val odm: OdmIntakeProperties = OdmIntakeProperties(),
    val payload: PayloadProperties = PayloadProperties(),
    val result: ResultProperties = ResultProperties(),
    val stub: StubProperties = StubProperties(),
)

/**
 * The stub wired against a time-skipping Temporal test server, with the throwaway W1 on the configured queue.
 * [configure] receives defaults whose ODM namespace already matches the test server's.
 */
class StubHarness(
    odmWorker: Boolean = true,
    temporalReachable: Boolean = true,
    timeSkipping: Boolean = true,
    configure: (Settings) -> Settings = { it },
) : AutoCloseable {

    private val mapper = JsonConfig().temporalObjectMapper()
    private val env: TestWorkflowEnvironment = TestWorkflowEnvironment.newInstance(
        TestEnvironmentOptions.newBuilder().setUseTimeskipping(timeSkipping).setWorkflowClientOptions(
            WorkflowClientOptions.newBuilder().setDataConverter(JsonConfig().temporalDataConverter(mapper)).build(),
        ).build(),
    )
    val settings: Settings = configure(Settings(odm = OdmIntakeProperties(namespace = env.namespace)))
    val client: WorkflowClient = if (temporalReachable) env.workflowClient else unreachableClient()
    val mockMvc: MockMvc

    init {
        FakeOdm.reset()
        StubWorkflows.register(env.newWorker(settings.temporal.taskQueue))
        if (odmWorker) env.newWorker(settings.odm.taskQueue).registerWorkflowImplementationTypes(FakeIntakeWorkflow::class.java)
        env.start()
        mockMvc = MockMvcBuilders.standaloneSetup(DeviationController(buildService()))
            .setControllerAdvice(ApiExceptionHandler())
            .addPlaceholderValue("api.path", "/deviations")
            .build()
    }

    fun post(body: String): ResultActions =
        mockMvc.perform(MockMvcRequestBuilders.post("/deviations").contentType(MediaType.APPLICATION_JSON).content(body))

    /** Posts [body] and returns the orchestrator workflow ID from the response. */
    fun postAndGetWorkflowId(body: String): String =
        mapper.readTree(post(body).andReturn().response.contentAsString).get("orchestratorWorkflowId").asText()

    /** Blocks until the stub run completes; time skipping advances while waiting. */
    fun awaitCompletion(orchestratorWorkflowId: String): StubRunResult =
        client.newUntypedWorkflowStub(orchestratorWorkflowId).getResult(StubRunResult::class.java)

    fun state(orchestratorWorkflowId: String): StubState =
        client.newWorkflowStub(com.example.demo.workflow.OrchestratorStubWorkflow::class.java, orchestratorWorkflowId).getState()

    /** Waits (wall clock) until W1 has been placed on the queue, then lets a moment pass to show nothing else happens. */
    fun stateOnceChildStarted(orchestratorWorkflowId: String): StubState {
        val deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (System.nanoTime() < deadline) {
            val started = runCatching { state(orchestratorWorkflowId) }.getOrNull()?.odmRunId != null
            if (started) break
            Thread.sleep(50)
        }
        Thread.sleep(500)
        return state(orchestratorWorkflowId)
    }

    fun json(text: String): JsonNode = mapper.readTree(text)

    override fun close() = env.close()

    private fun buildService(): DeviationIntakeService {
        val template = PayloadTemplate.load(settings.payload.template, mapper)
        val planner = RunPlanner(
            settings.odm, settings.payload, settings.result, settings.stub,
            IdTemplateResolver(settings.payload.paths) { UUID.randomUUID().toString() },
        )
        return DeviationIntakeService(
            settings.api, settings.odm, PayloadPreparer(settings.payload, template, mapper), planner,
            StubWorkflowLauncher(client, settings.temporal), mapper,
        )
    }

    private fun unreachableClient(): WorkflowClient {
        val options = WorkflowServiceStubsOptions.newBuilder()
            .setTarget("127.0.0.1:1")
            .setRpcTimeout(Duration.ofSeconds(1))
            .setRpcRetryOptions(RpcRetryOptions.newBuilder().setExpiration(Duration.ofSeconds(1)).buildWithDefaultsFrom(RpcRetryOptions.getDefaultInstance()))
            .build()
        return WorkflowClient.newInstance(WorkflowServiceStubs.newServiceStubs(options))
    }
}
