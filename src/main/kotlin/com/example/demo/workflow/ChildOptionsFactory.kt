package com.example.demo.workflow

import com.example.demo.config.CancellationTypeOption
import com.example.demo.config.ChildOptionsProperties
import com.example.demo.config.ParentClosePolicyOption
import com.example.demo.config.RetryProperties
import com.example.demo.config.WorkflowIdReuseOption
import io.temporal.api.enums.v1.ParentClosePolicy
import io.temporal.api.enums.v1.WorkflowIdReusePolicy
import io.temporal.common.RetryOptions
import io.temporal.workflow.ChildWorkflowCancellationType
import io.temporal.workflow.ChildWorkflowOptions

/** Translates the configured child options into Temporal's. Anything left unset keeps Temporal's default. */
object ChildOptionsFactory {

    fun build(config: StubRunConfig): ChildWorkflowOptions {
        val options = config.childOptions
        val builder = ChildWorkflowOptions.newBuilder()
            .setWorkflowId(config.odmWorkflowId)
            .setNamespace(config.namespace)
            .setTaskQueue(config.taskQueue)
        options.workflowExecutionTimeout?.let(builder::setWorkflowExecutionTimeout)
        options.workflowRunTimeout?.let(builder::setWorkflowRunTimeout)
        options.workflowTaskTimeout?.let(builder::setWorkflowTaskTimeout)
        options.retry?.let { builder.setRetryOptions(retryOptions(it)) }
        options.parentClosePolicy?.let { builder.setParentClosePolicy(parentClosePolicy(it)) }
        options.workflowIdReusePolicy?.let { builder.setWorkflowIdReusePolicy(idReusePolicy(it)) }
        options.cancellationType?.let { builder.setCancellationType(cancellationType(it)) }
        return builder.build()
    }

    private fun retryOptions(retry: RetryProperties): RetryOptions {
        val builder = RetryOptions.newBuilder().setMaximumAttempts(retry.maximumAttempts)
        retry.initialInterval?.let(builder::setInitialInterval)
        retry.backoffCoefficient?.let(builder::setBackoffCoefficient)
        retry.maximumInterval?.let(builder::setMaximumInterval)
        if (retry.nonRetryableTypes.isNotEmpty()) builder.setDoNotRetry(*retry.nonRetryableTypes.toTypedArray())
        return builder.build()
    }

    private fun parentClosePolicy(option: ParentClosePolicyOption) =
        ParentClosePolicy.valueOf("PARENT_CLOSE_POLICY_${option.name}")

    private fun idReusePolicy(option: WorkflowIdReuseOption) =
        WorkflowIdReusePolicy.valueOf("WORKFLOW_ID_REUSE_POLICY_${option.name}")

    private fun cancellationType(option: CancellationTypeOption) =
        ChildWorkflowCancellationType.valueOf(option.name)
}
