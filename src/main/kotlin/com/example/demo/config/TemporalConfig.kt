package com.example.demo.config

import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext
import io.temporal.client.WorkflowClient
import io.temporal.client.WorkflowClientOptions
import io.temporal.common.converter.DataConverter
import io.temporal.serviceclient.RpcRetryOptions
import io.temporal.serviceclient.SimpleSslContextBuilder
import io.temporal.serviceclient.WorkflowServiceStubs
import io.temporal.serviceclient.WorkflowServiceStubsOptions
import io.temporal.worker.WorkerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.SmartLifecycle
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.io.FileInputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory

/** Connects to Temporal and runs the worker for the stub workflow. Disabled when tests bring their own client. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "temporal", name = ["connection-enabled"], havingValue = "true", matchIfMissing = true)
class TemporalConfig {

    @Bean(destroyMethod = "shutdown")
    fun workflowServiceStubs(temporal: TemporalProperties): WorkflowServiceStubs =
        WorkflowServiceStubs.newServiceStubs(serviceStubsOptions(temporal))

    @Bean
    fun workflowClient(stubs: WorkflowServiceStubs, temporal: TemporalProperties, dataConverter: DataConverter): WorkflowClient =
        WorkflowClient.newInstance(
            stubs,
            WorkflowClientOptions.newBuilder().setNamespace(temporal.namespace).setDataConverter(dataConverter).build(),
        )

    @Bean
    fun stubWorkerLifecycle(client: WorkflowClient, temporal: TemporalProperties): SmartLifecycle {
        val factory = WorkerFactory.newInstance(client)
        StubWorkflows.register(factory.newWorker(temporal.taskQueue))
        return WorkerLifecycle(factory, temporal.requestTimeout)
    }

    private fun serviceStubsOptions(temporal: TemporalProperties): WorkflowServiceStubsOptions {
        val retry = RpcRetryOptions.newBuilder().setExpiration(temporal.requestTimeout)
            .buildWithDefaultsFrom(RpcRetryOptions.getDefaultInstance())
        val builder = WorkflowServiceStubsOptions.newBuilder()
            .setTarget(temporal.target)
            .setRpcTimeout(temporal.requestTimeout)
            .setRpcRetryOptions(retry)
        if (temporal.tls.enabled) builder.setSslContext(sslContext(temporal.tls))
        return builder.build()
    }

    private fun sslContext(tls: TlsProperties): SslContext {
        val builder = tls.clientCertPath?.let { clientAuthBuilder(it, requireNotNull(tls.clientKeyPath)) }
            ?: SimpleSslContextBuilder.noKeyOrCertChain()
        tls.serverCaPath?.let { builder.setTrustManager(trustManagerFor(it)) }
        return builder.build()
    }

    private fun clientAuthBuilder(certPath: String, keyPath: String): SimpleSslContextBuilder =
        FileInputStream(certPath).use { cert -> FileInputStream(keyPath).use { key -> SimpleSslContextBuilder.forPKCS8(cert, key) } }

    private fun trustManagerFor(caPath: String): TrustManager {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        FileInputStream(caPath).use { store.setCertificateEntry("server-ca", CertificateFactory.getInstance("X.509").generateCertificate(it)) }
        return TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }.trustManagers.first()
    }
}
