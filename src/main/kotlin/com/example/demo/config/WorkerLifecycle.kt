package com.example.demo.config

import io.temporal.worker.WorkerFactory
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Starts the stub's worker, retrying in the background while Temporal is unreachable so the application
 * itself still boots (requests answer 503 until the worker is up).
 */
class WorkerLifecycle(
    private val factory: WorkerFactory,
    private val retryDelay: Duration,
) : SmartLifecycle {

    private val log = LoggerFactory.getLogger(WorkerLifecycle::class.java)
    private var retries: ScheduledExecutorService? = null

    @Volatile
    private var running = false

    override fun start() {
        running = true
        if (!tryStart()) {
            retries = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "stub-worker-start").apply { isDaemon = true } }
                .also { it.scheduleWithFixedDelay(::retryStart, retryDelay.toMillis(), retryDelay.toMillis(), TimeUnit.MILLISECONDS) }
        }
    }

    override fun stop() {
        running = false
        retries?.shutdownNow()
        if (factory.isStarted) factory.shutdown()
    }

    override fun isRunning(): Boolean = running

    private fun retryStart() {
        if (running && tryStart()) retries?.shutdown()
    }

    private fun tryStart(): Boolean = try {
        factory.start()
        log.info("Stub worker started")
        true
    } catch (e: RuntimeException) {
        log.warn("Temporal not reachable yet, will retry in {}: {}", retryDelay, e.message)
        false
    }
}
