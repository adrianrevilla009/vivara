package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.adrianrevilla009.vivara.integration.application.Answer
import io.github.adrianrevilla009.vivara.integration.domain.Address
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.integration.domain.Webhook
import io.github.adrianrevilla009.vivara.integration.domain.WebhookId
import io.kotest.matchers.shouldBe
import org.apache.hc.client5.http.DnsResolver
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors

class HttpCallerTest {
    /** Names that lead somewhere else than their owner says. */
    private val names =
        object : DnsResolver {
            override fun resolve(host: String) =
                when (host) {
                    "inside.example" -> arrayOf(InetAddress.getByName("10.0.0.7"), InetAddress.getByName("::1"))
                    else -> InetAddress.getAllByName(host)
                }

            override fun resolveCanonicalHostname(host: String) = host
        }

    private val caller =
        HttpCaller(WebhookProperties(setOf("localhost"), Duration.ofMillis(400)), names)

    @AfterEach
    fun close() = caller.close()

    private fun webhook(address: String) =
        Webhook(WebhookId(UUID.randomUUID()), Address.parse(address), setOf(Topic.MEMBER), Instant.now())

    private fun call(address: String) = caller.call(webhook(address), mapOf("webhook-id" to "1"), """{"a":"ñ"}""")

    @Test
    fun `a message arrives as it was signed`() {
        call("$OUTSIDE/ok?tool=1") shouldBe Answer(true, "HTTP 200")
        received.last() shouldBe """POST /ok?tool=1 1 application/json; charset=UTF-8 {"a":"ñ"}"""
    }

    @Test
    fun `only a success counts, and nobody sends us elsewhere`() {
        call("$OUTSIDE/broken") shouldBe Answer(false, "HTTP 500")
        call("$OUTSIDE/moved") shouldBe Answer(false, "HTTP 302")
        received.none { "/ok-after-move" in it } shouldBe true
    }

    @Test
    fun `an answer that never ends does not hold us`() {
        val start = System.nanoTime()
        call("$OUTSIDE/slow") shouldBe Answer(false, "no answer in time")
        call("$OUTSIDE/endless") shouldBe Answer(true, "HTTP 200")
        (Duration.ofNanos(System.nanoTime() - start) < Duration.ofSeconds(3)) shouldBe true
        call("http://localhost:1/") shouldBe Answer(false, "no connection")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://inside.example/", "https://127.0.0.1/", "https://10.1.2.3/", "https://[::1]/",
            "https://169.254.169.254/", "https://0/", "https://2130706433/",
        ],
    )
    fun `our own network is never called, whatever a name says`(address: String) {
        call(address) shouldBe Answer(false, "host not found")
    }

    @Test
    fun `only https on its usual port is accepted`() {
        fun accepts(address: String) = caller.accepts(webhook(address))
        accepts("https://example.com/a") shouldBe true
        accepts("https://example.com:443/a") shouldBe true
        accepts("http://example.com/a") shouldBe false
        accepts("https://example.com:6379/") shouldBe false
        call("http://example.com/a") shouldBe Answer(false, "address not allowed")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "0.1.2.3", "10.0.0.1", "100.64.1.1", "127.8.8.8", "169.254.169.254", "172.31.0.1", "192.168.1.1",
            "198.19.0.1", "224.0.0.1", "255.255.255.255", "::1", "::", "fe80::1", "fc00::1", "fd12::1", "ff02::1",
            "64:ff9b::a00:1", "2002:a00:1::1", "2001::1", "2001:db8::1", "::ffff:10.0.0.1",
        ],
    )
    fun `an address that is not on the public internet is known`(address: String) {
        Addresses.isPublic(InetAddress.getByName(address)) shouldBe false
    }

    @ParameterizedTest
    @ValueSource(strings = ["1.1.1.1", "93.184.216.34", "172.32.0.1", "192.169.0.1", "2606:4700::1111"])
    fun `public addresses may be called`(address: String) {
        Addresses.isPublic(InetAddress.getByName(address)) shouldBe true
    }

    companion object {
        private val received = ConcurrentLinkedQueue<String>()
        private val threads = Executors.newVirtualThreadPerTaskExecutor()
        private val server =
            HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
                createContext("/", ::answer)
                executor = threads
                start()
            }
        private val OUTSIDE = "http://localhost:${server.address.port}"

        private fun answer(exchange: HttpExchange) {
            val headers = exchange.requestHeaders
            received +=
                listOf(
                    exchange.requestMethod,
                    "${exchange.requestURI}",
                    headers.getFirst("webhook-id"),
                    headers.getFirst("Content-Type"),
                    exchange.requestBody.readAllBytes().decodeToString(),
                ).joinToString(" ")
            when (exchange.requestURI.path) {
                "/broken" -> {
                    exchange.sendResponseHeaders(500, -1)
                }

                "/moved" -> {
                    exchange.responseHeaders.add("Location", "/ok-after-move")
                    exchange.sendResponseHeaders(302, -1)
                }

                "/slow" -> {
                    Thread.sleep(1500)
                }

                "/endless" -> {
                    exchange.sendResponseHeaders(200, 0)
                    try {
                        while (true) exchange.responseBody.write(ByteArray(1024))
                    } catch (_: IOException) {
                        // They hung up, as they should.
                    }
                }

                else -> {
                    exchange.sendResponseHeaders(200, -1)
                }
            }
            exchange.close()
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            server.stop(0)
            threads.shutdownNow()
        }
    }
}
