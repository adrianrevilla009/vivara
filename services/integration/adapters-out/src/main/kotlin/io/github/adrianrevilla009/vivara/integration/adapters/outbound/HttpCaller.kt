package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import io.github.adrianrevilla009.vivara.integration.application.Answer
import io.github.adrianrevilla009.vivara.integration.application.Caller
import io.github.adrianrevilla009.vivara.integration.domain.Webhook
import org.apache.hc.client5.http.DnsResolver
import org.apache.hc.client5.http.SystemDefaultDnsResolver
import org.apache.hc.client5.http.classic.methods.HttpPost
import org.apache.hc.client5.http.config.ConnectionConfig
import org.apache.hc.client5.http.config.RequestConfig
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient
import org.apache.hc.client5.http.impl.classic.HttpClients
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder
import org.apache.hc.core5.http.ContentType
import org.apache.hc.core5.http.io.entity.StringEntity
import org.apache.hc.core5.util.Timeout
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Component
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLException

@ConfigurationProperties("vivara.webhooks")
data class WebhookProperties(
    /** Hosts that may be inside our network and without TLS: for tests in a local cluster only. */
    val trustedHosts: Set<String> = emptySet(),
    val timeout: Duration = Duration.parse("PT10S"),
)

/**
 * Calls the tools of tenants. The address is theirs to choose, so it could be one of ours: a name is looked
 * up here, and the connection goes to exactly what was found and checked. Redirects are not followed.
 */
@Component
@EnableConfigurationProperties(WebhookProperties::class)
class HttpCaller(
    private val properties: WebhookProperties,
    private val names: DnsResolver,
) : Caller,
    AutoCloseable {
    @Autowired
    constructor(properties: WebhookProperties) : this(properties, SystemDefaultDnsResolver.INSTANCE)

    private val timeout = Timeout.of(properties.timeout)
    private val clock =
        Executors.newSingleThreadScheduledExecutor { work ->
            Thread(work, "webhook-timeouts").also { it.isDaemon = true }
        }
    private val http: CloseableHttpClient =
        HttpClients
            .custom()
            .setConnectionManager(
                PoolingHttpClientConnectionManagerBuilder
                    .create()
                    .setDnsResolver(PublicOnly())
                    .setMaxConnTotal(MOST_CONNECTIONS)
                    .setMaxConnPerRoute(MOST_FOR_ONE)
                    .setDefaultConnectionConfig(
                        ConnectionConfig
                            .custom()
                            .setConnectTimeout(timeout)
                            .setSocketTimeout(timeout)
                            .setTimeToLive(Timeout.ofMinutes(1))
                            .build(),
                    ).build(),
            ).setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(timeout).build())
            .disableRedirectHandling()
            .disableAutomaticRetries()
            .disableCookieManagement()
            .disableAuthCaching()
            .setUserAgent("Vivara-Webhooks/1")
            .build()

    override fun accepts(webhook: Webhook): Boolean {
        val address = webhook.address.value
        val isUsual = address.scheme == "https" && address.port in setOf(-1, HTTPS)
        return address.host in properties.trustedHosts || isUsual
    }

    override fun call(
        webhook: Webhook,
        headers: Map<String, String>,
        body: String,
    ): Answer {
        // It was accepted once, and the rules may be stricter today.
        if (!accepts(webhook)) return Answer(false, "address not allowed")
        val request = HttpPost(webhook.address.value)
        headers.forEach(request::setHeader)
        request.entity = StringEntity(body, ContentType.APPLICATION_JSON)
        // The timeouts above are for a single read: somebody could send one byte at a time for ever.
        val isLate = AtomicBoolean()
        val giveUp = {
            isLate.set(true) // first: aborting wakes the other thread at once
            request.abort()
        }
        val end = clock.schedule(giveUp, properties.timeout.toMillis(), TimeUnit.MILLISECONDS)
        return try {
            // Only the status counts. The rest is not read.
            http.execute(request) { answer ->
                Answer(answer.code in SUCCESS, "HTTP ${answer.code}").also { request.abort() }
            }
        } catch (failure: IOException) {
            LOG.info("The webhook {} was not reached: {}", webhook.id, failure.javaClass.simpleName)
            Answer(false, failure.inWords(isLate.get()))
        } finally {
            end.cancel(false)
        }
    }

    override fun close() {
        clock.shutdownNow()
        http.close()
    }

    /** Without what the other side said, and without telling what our network looks like. */
    private fun IOException.inWords(isLate: Boolean) =
        when {
            isLate || this is SocketTimeoutException -> "no answer in time"
            this is UnknownHostException -> "host not found"
            this is SSLException -> "no secure connection"
            else -> "no connection"
        }

    private inner class PublicOnly : DnsResolver {
        override fun resolve(host: String): Array<InetAddress> {
            val found = names.resolve(host)
            if (host in properties.trustedHosts) return found
            val open = found.filter(Addresses::isPublic)
            if (open.isEmpty()) throw UnknownHostException("No public address")
            return open.toTypedArray()
        }

        override fun resolveCanonicalHostname(host: String): String = names.resolveCanonicalHostname(host)
    }

    private companion object {
        private val LOG = LoggerFactory.getLogger(HttpCaller::class.java)
        const val HTTPS = 443
        const val MOST_CONNECTIONS = 50
        const val MOST_FOR_ONE = 2
        val SUCCESS = 200..299
    }
}
