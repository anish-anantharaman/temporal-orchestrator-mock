package com.example.demo.service

import com.example.demo.config.TemporalProperties
import com.example.demo.workflow.OrchestratorStubWorkflow
import com.example.demo.workflow.StubRunInput
import com.example.demo.workflow.StubRunResult
import com.example.demo.workflow.StubState
import io.grpc.StatusRuntimeException
import io.temporal.client.WorkflowClient
import io.temporal.client.WorkflowOptions
import io.temporal.client.WorkflowServiceException
import io.temporal.client.WorkflowStub
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The only place that talks to Temporal on behalf of the REST layer. */
class StubWorkflowLauncher(
    private val client: WorkflowClient,
    private val temporal: TemporalProperties,
) {

    /** Starts the stub workflow and returns its run ID. */
    fun start(workflowId: String, input: StubRunInput): String = reachingTemporal {
        val options = WorkflowOptions.newBuilder().setWorkflowId(workflowId).setTaskQueue(temporal.taskQueue).build()
        val stub = client.newWorkflowStub(OrchestratorStubWorkflow::class.java, options)
        WorkflowClient.start(stub::run, input).runId
    }

    /** True once the run has completed (which is right after it recorded the ACK); false if [timeout] passes first. */
    fun awaitCompletion(workflowId: String, timeout: Duration): Boolean = reachingTemporal {
        try {
            client.newUntypedWorkflowStub(workflowId)
                .getResult(timeout.toMillis(), TimeUnit.MILLISECONDS, StubRunResult::class.java)
            true
        } catch (e: TimeoutException) {
            false
        }
    }

    fun queryState(workflowId: String): StubState = reachingTemporal {
        client.newWorkflowStub(OrchestratorStubWorkflow::class.java, workflowId).getState()
    }

    private fun <T> reachingTemporal(call: () -> T): T = try {
        call()
    } catch (e: WorkflowServiceException) {
        throw TemporalUnavailableException(e)
    } catch (e: StatusRuntimeException) {
        throw TemporalUnavailableException(e)
    }
}
