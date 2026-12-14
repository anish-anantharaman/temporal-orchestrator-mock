package com.example.demo.config

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated
import java.time.Duration

data class TlsProperties(
    val enabled: Boolean = false,
    val clientCertPath: String? = null,
    val clientKeyPath: String? = null,
    val serverCaPath: String? = null,
)

/** Connection of this stub to Temporal. The ODM target lives in [OdmIntakeProperties]. */
@ConfigurationProperties("temporal")
@Validated
data class TemporalProperties(
    @field:NotBlank val target: String = "localhost:7233",
    @field:NotBlank val namespace: String = "om",
    @field:NotBlank val taskQueue: String = "om-orchestrator-stub-task-queue",
    @field:NotNull val requestTimeout: Duration = Duration.ofSeconds(10),
    /** When false no Temporal connection or worker is created (used by tests that supply their own client). */
    val connectionEnabled: Boolean = true,
    @field:Valid val tls: TlsProperties = TlsProperties(),
)
