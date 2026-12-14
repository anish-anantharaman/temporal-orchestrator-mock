package com.example.demo.config

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated

enum class UnknownAckPolicy { TREAT_AS_ACCEPTED, TREAT_AS_REJECTED, FAIL }

data class ResultPaths(
    @field:NotBlank val status: String = "/status",
    @field:NotBlank val deviationId: String = "/deviationId",
    @field:NotBlank val errors: String = "/errors",
)

/** How to read the ACK that W1 returns. */
@ConfigurationProperties("result")
@Validated
data class ResultProperties(
    @field:Valid val paths: ResultPaths = ResultPaths(),
    @field:NotBlank val acceptedValue: String = "ACCEPTED",
    @field:NotBlank val rejectedValue: String = "REJECTED",
    @field:NotNull val onUnknown: UnknownAckPolicy = UnknownAckPolicy.FAIL,
)
