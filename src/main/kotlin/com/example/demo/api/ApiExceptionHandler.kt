package com.example.demo.api

import com.example.demo.service.InvalidPayloadException
import com.example.demo.service.PayloadTooLargeException
import com.example.demo.service.TemporalUnavailableException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class ApiExceptionHandler {
    private val log = LoggerFactory.getLogger(ApiExceptionHandler::class.java)

    @ExceptionHandler(InvalidPayloadException::class)
    fun invalidPayload(e: InvalidPayloadException) = error(HttpStatus.BAD_REQUEST, e.message)

    @ExceptionHandler(PayloadTooLargeException::class)
    fun tooLarge(e: PayloadTooLargeException) = error(HttpStatus.CONTENT_TOO_LARGE, e.message)

    @ExceptionHandler(TemporalUnavailableException::class)
    fun temporalUnavailable(e: TemporalUnavailableException): ResponseEntity<ErrorResponse> {
        log.warn("Temporal unavailable: {}", e.cause?.message)
        return error(HttpStatus.SERVICE_UNAVAILABLE, "Temporal is unavailable")
    }

    private fun error(status: HttpStatus, message: String?) =
        ResponseEntity.status(status).body(ErrorResponse(message ?: status.reasonPhrase))
}
