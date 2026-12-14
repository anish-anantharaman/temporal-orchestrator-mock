package com.example.demo.service

class InvalidPayloadException(message: String) : RuntimeException(message)

class PayloadTooLargeException(sizeBytes: Int, maxBytes: Long) :
    RuntimeException("Payload of $sizeBytes bytes exceeds the limit of $maxBytes bytes")

class TemporalUnavailableException(cause: Throwable) : RuntimeException("Temporal is unavailable", cause)
