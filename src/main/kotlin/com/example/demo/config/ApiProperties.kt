package com.example.demo.config

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated
import java.time.Duration

enum class ResponseMode { ASYNC, WAIT_FOR_ACK }

@ConfigurationProperties("api")
@Validated
data class ApiProperties(
    @field:NotBlank @field:Pattern(regexp = "/.*", message = "must start with '/'")
    val path: String = "/deviations",
    @field:NotNull val responseMode: ResponseMode = ResponseMode.ASYNC,
    @field:NotNull val ackWaitTimeout: Duration = Duration.ofSeconds(10),
)
