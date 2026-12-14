package com.example.demo.workflow

import com.example.demo.config.ResultProperties
import com.example.demo.support.JsonPointers
import com.fasterxml.jackson.databind.JsonNode

data class InterpretedAck(val status: AckStatus, val deviationId: String?, val errors: JsonNode?)

/** Reads the ACK returned by W1 through the configured pointers. */
class AckInterpreter(private val config: ResultProperties) {

    fun interpret(ack: JsonNode?): InterpretedAck {
        if (ack == null || ack.isNull) return InterpretedAck(AckStatus.UNKNOWN, null, null)
        return InterpretedAck(
            status = statusOf(JsonPointers.readScalar(ack, config.paths.status)),
            deviationId = JsonPointers.readScalar(ack, config.paths.deviationId),
            errors = JsonPointers.readNode(ack, config.paths.errors),
        )
    }

    private fun statusOf(raw: String?): AckStatus = when (raw) {
        config.acceptedValue -> AckStatus.ACCEPTED
        config.rejectedValue -> AckStatus.REJECTED
        else -> AckStatus.UNKNOWN
    }
}
