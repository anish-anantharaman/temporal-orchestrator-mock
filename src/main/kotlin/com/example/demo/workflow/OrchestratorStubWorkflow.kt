package com.example.demo.workflow

import io.temporal.workflow.QueryMethod
import io.temporal.workflow.WorkflowInterface
import io.temporal.workflow.WorkflowMethod

@WorkflowInterface
interface OrchestratorStubWorkflow {

    @WorkflowMethod
    fun run(input: StubRunInput): StubRunResult

    @QueryMethod
    fun getState(): StubState
}
