package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.videosessions.application.Rooms
import io.github.adrianrevilla009.vivara.videosessions.application.RoomsAway
import io.github.adrianrevilla009.vivara.videosessions.application.Ticket
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.net.http.HttpClient
import java.time.Duration
import java.time.Instant
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Where LiveKit is, for this service and for browsers, and the key both sides sign with. */
@ConfigurationProperties("vivara.livekit")
class LiveKitSettings(
    val url: String,
    val publicUrl: String,
    val apiKey: String,
    val apiSecret: String,
) {
    init {
        // LiveKit asks for as much; a short one could be guessed from any ticket.
        require(apiSecret.length >= SHORTEST_SECRET) { "The secret of LiveKit needs $SHORTEST_SECRET characters" }
    }

    override fun toString() = "LiveKitSettings($url)"

    private companion object {
        const val SHORTEST_SECRET = 32
    }
}

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LiveKitSettings::class)
class LiveKitConfiguration

/**
 * Speaks LiveKit's room service (Twirp over HTTP) and signs its access tokens: a JWT with HMAC-SHA256 and
 * the grants in the claim `video`.
 */
@Component
class LiveKitRooms(
    private val settings: LiveKitSettings,
    private val time: TimeSource,
) : Rooms {
    private val client =
        RestClient
            .builder()
            .baseUrl(settings.url)
            .requestFactory(
                JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(PATIENCE).build()).apply {
                    setReadTimeout(PATIENCE)
                },
            ).build()

    override fun open(
        id: AppointmentId,
        emptyFor: Duration,
    ) {
        val seconds = emptyFor.toSeconds().coerceAtLeast(1)
        // With departure_timeout the room outlives a moment in which both are reconnecting.
        ask(
            "CreateRoom",
            mapOf(
                "name" to "$id",
                "empty_timeout" to seconds,
                "departure_timeout" to seconds,
                "max_participants" to 2,
            ),
        )
    }

    override fun close(id: AppointmentId) = ask("DeleteRoom", mapOf("room" to "$id"), isGoneFine = true)

    private fun ask(
        method: String,
        body: Map<String, Any>,
        isGoneFine: Boolean = false,
    ) {
        val now = time.now()
        // Creating and deleting rooms is one grant. It lasts for this one call.
        val token = sign(now, now + PATIENCE + PATIENCE, null, mapOf("roomCreate" to true))
        try {
            client
                .post()
                .uri("/twirp/livekit.RoomService/$method")
                .header("Authorization", "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .body(JSON.writeValueAsBytes(body))
                .retrieve()
                .onStatus({ isGoneFine && it == HttpStatus.NOT_FOUND }) { _, _ -> }
                .toBodilessEntity()
        } catch (failure: RestClientException) {
            throw RoomsAway(failure)
        }
    }

    override fun ticket(
        id: AppointmentId,
        person: Person,
        now: Instant,
    ): Ticket {
        val grants =
            mapOf(
                "room" to "$id",
                "roomJoin" to true,
                "canPublish" to true,
                "canSubscribe" to true,
                "canPublishData" to false,
            )
        return Ticket(settings.publicUrl, sign(now, now + TICKET, person, grants))
    }

    private fun sign(
        from: Instant,
        to: Instant,
        person: Person?,
        grants: Map<String, Any>,
    ): String {
        val claims =
            mapOf(
                "iss" to settings.apiKey,
                "sub" to person?.id?.toString(),
                "name" to person?.name?.value,
                // Clocks of two machines differ a little.
                "nbf" to from.epochSecond - LEEWAY,
                "exp" to to.epochSecond,
                "video" to grants,
            ).filterValues { it != null }
        val content = listOf(HEADER, claims).joinToString(".") { encoded(JSON.writeValueAsBytes(it)) }
        val mac = Mac.getInstance(ALGORITHM).apply { init(SecretKeySpec(settings.apiSecret.toByteArray(), ALGORITHM)) }
        return "$content.${encoded(mac.doFinal(content.toByteArray()))}"
    }

    private fun encoded(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private companion object {
        const val ALGORITHM = "HmacSHA256"
        const val LEEWAY = 10
        val HEADER = mapOf("alg" to "HS256", "typ" to "JWT")
        val PATIENCE: Duration = Duration.ofSeconds(5)

        /** To join with. Whoever is in stays in; LiveKit renews the token of a connection itself. */
        val TICKET: Duration = Duration.ofMinutes(5)
    }
}
