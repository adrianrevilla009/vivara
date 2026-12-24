package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.adrianrevilla009.vivara.integration.domain.ApiKey
import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.integration.domain.Grant
import io.github.adrianrevilla009.vivara.integration.domain.KeyName
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.time.Instant
import java.util.UUID

/** Against a small stand-in; the end-to-end tests use a real Keycloak. */
class KeycloakKeysTest {
    private val requests = mutableListOf<String>()
    private var client: JsonNode? = null
    private var signIns = 0
    private var isUp = true

    private val server =
        HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
            createContext("/", ::answer)
            start()
        }
    private val properties =
        AccountsProperties("http://localhost:${server.address.port}", "vivara", "integration-service", "top-secret")
    private val accounts = KeycloakKeys(properties)
    private val gym = TenantId.new()
    private val key =
        ApiKey(
            ApiKeyId(UUID.randomUUID()),
            KeyName("Website"),
            setOf(Grant.MEMBERS_READ, Grant.CLASSES_MANAGE),
            Instant.now(),
        )

    @AfterEach
    fun stop() = server.stop(0)

    private fun answer(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        val body = exchange.requestBody.readAllBytes().decodeToString()
        requests += "${exchange.requestMethod} ${exchange.requestURI}"
        val (status, text) =
            when {
                !isUp -> 503 to ""
                path.endsWith("/token") -> 200 to """{"access_token":"t${++signIns}","expires_in":60}"""
                exchange.requestHeaders.getFirst("Authorization") != "Bearer t$signIns" -> 401 to ""
                path.endsWith("/client-secret") -> 200 to """{"type":"secret","value":"s3cret"}"""
                else -> clients(exchange.requestMethod, body)
            }
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, if (text.isEmpty()) -1 else text.length.toLong())
        if (text.isNotEmpty()) exchange.responseBody.write(text.toByteArray())
        exchange.close()
    }

    private fun clients(
        method: String,
        body: String,
    ): Pair<Int, String> =
        when (method) {
            "GET" -> {
                200 to if (client == null) "[]" else """[{"id":"internal-1"}]"""
            }

            "POST" -> {
                if (client == null) (201 to "").also { client = JsonMapper().readTree(body) } else 409 to ""
            }

            "PUT" -> {
                (204 to "").also { client = JsonMapper().readTree(body) }
            }

            else -> {
                (204 to "").also { client = null }
            }
        }

    @Test
    fun `a key becomes a client that can only sign in for itself, for its tenant`() {
        accounts.open(gym, key) shouldBe "s3cret"
        val made = checkNotNull(client)
        made["clientId"].asString() shouldBe "vivara-key-${key.id}"
        listOf(
            "serviceAccountsEnabled",
            "publicClient",
            "standardFlowEnabled",
            "directAccessGrantsEnabled",
            "fullScopeAllowed",
        ).map { made[it].asBoolean() } shouldContainExactly listOf(true, false, false, false, false)
        val claims =
            made["protocolMappers"].values().filter { it["config"].has("claim.name") }.associate {
                it["config"]["claim.name"].asString() to it["config"]["claim.value"].asString()
            }
        claims shouldBe
            mapOf(
                "tid" to "$gym",
                "key_of" to "$gym",
                "key_id" to "${key.id}",
                "perms" to """["members:read","classes:manage"]""",
            )

        // Asked again after a lost answer.
        accounts.open(gym, key) shouldBe "s3cret"
        signIns shouldBe 1
    }

    @Test
    fun `a key rests, comes back and ends`() {
        accounts.close(key.id)
        accounts.allow(key.id, false)
        requests.none { it.startsWith("DELETE") || it.startsWith("PUT") } shouldBe true

        accounts.open(gym, key)
        accounts.allow(key.id, false)
        checkNotNull(client)["enabled"].asBoolean() shouldBe false
        accounts.close(key.id)
        client shouldBe null
        requests.last() shouldBe "DELETE /admin/realms/vivara/clients/internal-1"
    }

    @Test
    fun `while Keycloak is away the caller hears so, and later it works again`() {
        isUp = false
        shouldThrow<PlatformException> { accounts.open(gym, key) }
        isUp = true
        accounts.open(gym, key) shouldBe "s3cret"
        "$properties" shouldNotContain "top-secret"
    }
}
