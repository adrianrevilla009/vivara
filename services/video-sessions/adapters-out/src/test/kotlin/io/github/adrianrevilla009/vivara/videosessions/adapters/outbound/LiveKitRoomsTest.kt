package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.videosessions.application.RoomsAway
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Label
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.images.builder.Transferable
import org.testcontainers.utility.MountableFile.forHostPath
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.Base64
import kotlin.io.path.Path
import kotlin.io.path.div
import kotlin.io.path.readText

/** Against the real video server, so that names of fields and grants are the ones it knows. */
class LiveKitRoomsTest {
    private val url = "http://${server.host}:${server.getMappedPort(PORT)}"
    private val rooms = rooms(url)
    private val id = AppointmentId(UuidV7.generate())
    private val leo = Person(ActorId.new(), checkNotNull(Label.of("Leo")))
    private val hour = Duration.ofHours(1)

    private fun rooms(
        url: String,
        secret: String = SECRET,
    ) = LiveKitRooms(LiveKitSettings(url, "wss://video", "vivara", secret), TimeSource.system())

    /** What a browser asks before it joins. */
    private fun knock(token: String): Int {
        val request = HttpRequest.newBuilder(URI("$url/rtc/validate?access_token=$token")).build()
        return HttpClient.newHttpClient().use { it.send(request, HttpResponse.BodyHandlers.ofString()).statusCode() }
    }

    private fun ticket(now: Instant = Instant.now()) = rooms.ticket(id, leo, now).token

    @Test
    fun `a ticket opens its room while the room is there`() {
        knock(ticket()) shouldBe 404
        repeat(2) { rooms.open(id, hour) }
        knock(ticket()) shouldBe 200

        repeat(2) { rooms.close(id) }
        knock(ticket()) shouldBe 404
    }

    @Test
    fun `an old ticket and one signed by somebody else open nothing`() {
        rooms.open(id, hour)

        knock(ticket(Instant.now() - Duration.ofMinutes(10))) shouldBe 401
        knock(rooms(url, SECRET.reversed()).ticket(id, leo, Instant.now()).token) shouldBe 401
        rooms.close(id)
    }

    @Test
    fun `a server that is away or refuses is one problem`() {
        shouldThrow<RoomsAway> { rooms("http://localhost:1").open(id, hour) }
        shouldThrow<RoomsAway> { rooms(url, SECRET.reversed()).close(id) }
    }

    @Test
    fun `a server that never answers does not hold us for ever`() {
        ServerSocket(0).use { silent ->
            val asked = Instant.now()
            shouldThrow<RoomsAway> { rooms("http://localhost:${silent.localPort}").open(id, hour) }
            Duration.between(asked, Instant.now()) shouldBeLessThan Duration.ofSeconds(8)
        }
    }

    @Test
    fun `an address that knows no rooms is not a room`() {
        shouldThrow<RoomsAway> { rooms("$url/elsewhere").open(id, hour) }
    }

    @Test
    fun `a ticket names one person and one room, and lasts minutes`() {
        val now = Instant.parse("2027-01-11T09:00:00Z")
        val claims = JSON.readTree(Base64.getUrlDecoder().decode(ticket(now).split(".")[1]))

        claims["sub"].asString() shouldBe "${leo.id}"
        claims["name"].asString() shouldBe "Leo"
        claims["exp"].asLong() shouldBe (now + Duration.ofMinutes(5)).epochSecond
        claims["video"] shouldBe
            JSON.readTree(
                """
                {"room": "$id", "roomJoin": true, "canPublish": true, "canSubscribe": true, "canPublishData": false}
                """,
            )
    }

    @Test
    fun `secrets are long and stay out of logs`() {
        shouldThrow<IllegalArgumentException> { rooms(url, "short") }
        "${LiveKitSettings(url, "wss://video", "vivara", SECRET)}" shouldNotContain SECRET
        "${rooms.ticket(id, leo, Instant.now())}" shouldBe "Ticket(wss://video)"
    }

    private companion object {
        const val PORT = 7880
        const val ONLY_ITS_OWNER = 384 // 0600
        const val SECRET = "a-secret-for-tests-of-32-letters-or-more"

        /** What is deployed: the same version with the same settings. */
        val manifests = Path("../../../deploy/components/livekit/manifests")
        val image: String by lazy {
            val manifest = (manifests / "deployment.yaml").readText()
            checkNotNull(Regex("image: (\\S*livekit-server\\S*)").find(manifest)).groupValues[1]
        }

        val server: GenericContainer<*> by lazy {
            GenericContainer(image)
                .withCopyToContainer(forHostPath(manifests / "livekit.yaml"), "/etc/livekit/livekit.yaml")
                .withCopyToContainer(Transferable.of("vivara: $SECRET", ONLY_ITS_OWNER), "/etc/livekit-keys/keys")
                .withCommand("--config", "/etc/livekit/livekit.yaml")
                .withExposedPorts(PORT)
                .waitingFor(Wait.forHttp("/"))
                .apply { start() }
        }
    }
}
