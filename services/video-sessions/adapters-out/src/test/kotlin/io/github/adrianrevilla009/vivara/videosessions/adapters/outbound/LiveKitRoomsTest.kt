package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.videosessions.application.RoomsAway
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Label
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant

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
    fun `secrets are long and stay out of logs`() {
        shouldThrow<IllegalArgumentException> { rooms(url, "short") }
        "${LiveKitSettings(url, "wss://video", "vivara", SECRET)}" shouldNotContain SECRET
        "${rooms.ticket(id, leo, Instant.now())}" shouldBe "Ticket(wss://video)"
    }

    private companion object {
        const val PORT = 7880
        const val SECRET = "a-secret-for-tests-of-32-letters-or-more"

        // The version of deploy/components/livekit.
        val server: GenericContainer<*> by lazy {
            GenericContainer("livekit/livekit-server:v1.14.1")
                .withEnv("LIVEKIT_CONFIG", "port: $PORT\nroom:\n  auto_create: false\nkeys:\n  vivara: $SECRET\n")
                .withExposedPorts(PORT)
                .waitingFor(Wait.forHttp("/"))
                .apply { start() }
        }
    }
}
