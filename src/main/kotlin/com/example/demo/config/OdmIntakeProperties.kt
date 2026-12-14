package com.example.demo.config

import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated
import java.time.Duration

enum class ParentClosePolicyOption { TERMINATE, REQUEST_CANCEL, ABANDON }

enum class WorkflowIdReuseOption {
    ALLOW_DUPLICATE, ALLOW_DUPLICATE_FAILED_ONLY, REJECT_DUPLICATE, TERMINATE_IF_RUNNING
}

enum class CancellationTypeOption { TRY_CANCEL, WAIT_CANCELLATION_COMPLETED, ABANDON }

/** Child retry policy. Absent means "no retry policy", which is Temporal's default for child workflows. */
data class RetryProperties(
    /** 0 means unlimited. */
    @field:Min(0) val maximumAttempts: Int = 0,
    val initialInterval: Duration? = null,
    val backoffCoefficient: Double? = null,
    val maximumInterval: Duration? = null,
    val nonRetryableTypes: List<String> = emptyList(),
)

/** Every value is optional; unset means "leave it to Temporal's default" (unbounded where Temporal allows). */
data class ChildOptionsProperties(
    val workflowExecutionTimeout: Duration? = null,
    val workflowRunTimeout: Duration? = null,
    val workflowTaskTimeout: Duration? = null,
    @field:Valid val retry: RetryProperties? = null,
    val parentClosePolicy: ParentClosePolicyOption? = null,
    val workflowIdReusePolicy: WorkflowIdReuseOption? = null,
    val cancellationType: CancellationTypeOption? = null,
)

/** Where and how W1 is started on ODM's side. */
@ConfigurationProperties("odm.intake")
@Validated
data class OdmIntakeProperties(
    @field:NotBlank val workflowType: String = "DeviationIntakeWorkflow",
    @field:NotBlank val namespace: String = "om",
    @field:NotBlank val taskQueue: String = "odm-intake-task-queue",
    @field:NotBlank val workflowIdTemplate: String = "odm-{orderId}-{deviationKey}-{deviationStatus}-intake",
    @field:Valid val childOptions: ChildOptionsProperties = ChildOptionsProperties(),
)
