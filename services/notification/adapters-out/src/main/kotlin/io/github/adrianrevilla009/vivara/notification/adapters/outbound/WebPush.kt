package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.notification.application.Delivery
import io.github.adrianrevilla009.vivara.notification.application.Push
import io.github.adrianrevilla009.vivara.notification.domain.Kind
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.Subscription
import io.github.adrianrevilla009.vivara.notification.domain.Text
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.io.IOException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.security.GeneralSecurityException
import java.time.Duration

@ConfigurationProperties("vivara.push")
data class PushProperties(
    /** The key browsers subscribe with: a point of P-256, URL-safe Base64. */
    val publicKey: String,
    /** Its private half, PKCS #8 in Base64. */
    val privateKey: String,
    /** Whom a push service may write to about misuse: a `mailto:` or `https:` address. */
    val contact: String,
    /** The push services of the known browsers; no other address is ever called. */
    val hosts: Set<String>,
) {
    override fun toString() = "PushProperties(hosts=$hosts)"
}

/** Web push (RFC 8030): encrypts a message for one browser and hands it to the push service of that browser. */
@Component
@EnableConfigurationProperties(PushProperties::class)
class WebPush(
    properties: PushProperties,
    private val http: HttpClient,
    private val time: TimeSource,
) : Push {
    @Autowired
    constructor(properties: PushProperties) : this(
        properties,
        // Redirects are not followed: they could lead to an address that was never checked.
        client(),
        TimeSource.system(),
    )

    private val identity = PushIdentity(properties)
    private val json = JsonMapper()

    override fun send(
        subscription: Subscription,
        message: Message,
        text: Text,
    ): Delivery {
        val payload =
            json.writeValueAsBytes(
                mapOf(
                    "title" to text.subject,
                    "body" to text.body,
                    "tag" to "${message.booking}",
                    "url" to "/${text.page.name.lowercase()}",
                ),
            )
        val sealed = sealed(payload, subscription) ?: return Delivery.Gone
        return try {
            answered(http.send(request(subscription, message, sealed), BodyHandlers.discarding()).statusCode())
        } catch (failure: IOException) {
            LOG.warn("A push service was not reached: {}", failure.javaClass.simpleName)
            Delivery.Failed("push service: ${failure.javaClass.simpleName}")
        }
    }

    /** Null when the keys of the browser are no keys: nothing can ever be sent to it. */
    private fun sealed(
        payload: ByteArray,
        subscription: Subscription,
    ): ByteArray? =
        try {
            PushEncryption.encrypt(payload, subscription)
        } catch (failure: GeneralSecurityException) {
            LOG.warn("The keys of a browser cannot be used: {}", failure.javaClass.simpleName)
            null
        }

    private fun request(
        subscription: Subscription,
        message: Message,
        sealed: ByteArray,
    ): HttpRequest {
        val now = time.now()
        val seconds = Duration.between(now, message.expiresAt).toSeconds().coerceAtLeast(0)
        return HttpRequest
            .newBuilder(subscription.endpoint)
            .timeout(TIMEOUT)
            .header("Authorization", identity.authorization(subscription.endpoint, now))
            .header("Content-Encoding", "aes128gcm")
            .header("Content-Type", "application/octet-stream")
            .header("TTL", "$seconds")
            .header("Urgency", if (message.kind == Kind.CONFIRMED) "normal" else "high")
            // One that is sent twice replaces the first while the browser is away.
            .header("Topic", "${message.id}".filter { it != '-' })
            .POST(BodyPublishers.ofByteArray(sealed))
            .build()
    }

    private fun answered(status: Int): Delivery =
        when (status) {
            in SUCCESS -> Delivery.Done
            NOT_FOUND, GONE -> Delivery.Gone
            else -> Delivery.Failed("push service: HTTP $status")
        }

    internal companion object {
        fun client(): HttpClient =
            HttpClient
                .newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build()

        private val LOG = LoggerFactory.getLogger(WebPush::class.java)
        private val TIMEOUT: Duration = Duration.ofSeconds(5)
        private val SUCCESS = 200..299
        private const val NOT_FOUND = 404
        private const val GONE = 410
    }
}
