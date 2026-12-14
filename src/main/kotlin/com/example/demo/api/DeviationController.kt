package com.example.demo.api

import com.example.demo.service.DeviationIntakeService
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/** The single endpoint. The request body IS the deviation payload; it is handed over as raw bytes. */
@RestController
class DeviationController(private val intakeService: DeviationIntakeService) {

    @PostMapping("\${api.path}", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun submit(@RequestBody body: ByteArray): ResponseEntity<DeviationResponse> {
        val result = intakeService.submit(body)
        val status = if (result.acknowledged) HttpStatus.OK else HttpStatus.ACCEPTED
        return ResponseEntity.status(status).body(result.response)
    }
}
