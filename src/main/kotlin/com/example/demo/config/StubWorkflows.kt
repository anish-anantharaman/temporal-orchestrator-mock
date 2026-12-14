package com.example.demo.config

import com.example.demo.workflow.OrchestratorStubWorkflowImpl
import io.temporal.worker.Worker

/** Registration of the stub workflow on a worker, shared by the app and by tests. */
object StubWorkflows {
    fun register(worker: Worker) {
        worker.registerWorkflowImplementationTypes(OrchestratorStubWorkflowImpl::class.java)
    }
}
