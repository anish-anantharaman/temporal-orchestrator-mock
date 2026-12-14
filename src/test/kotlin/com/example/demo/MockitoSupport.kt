package com.example.demo

import org.mockito.ArgumentMatchers

/** Mockito matchers return null, which Kotlin rejects for non-null parameters; this returns a typed null instead. */
@Suppress("UNCHECKED_CAST")
fun <T> anyNonNull(type: Class<T>): T {
    ArgumentMatchers.any(type)
    return null as T
}
