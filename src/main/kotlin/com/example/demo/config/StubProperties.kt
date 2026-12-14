package com.example.demo.config

import jakarta.validation.constraints.NotBlank
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated

/** Settings of the stub orchestrator workflow itself. */
@ConfigurationProperties("stub")
@Validated
data class StubProperties(
    @field:NotBlank val workflowIdTemplate: String = "om-order-{orderId}-{uuid}",
)
