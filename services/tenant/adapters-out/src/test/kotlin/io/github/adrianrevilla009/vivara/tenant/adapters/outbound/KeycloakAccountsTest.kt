package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.tenant.domain.Language
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.TenantName
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.TenantType
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.MountableFile
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

private const val PASSWORD = "only-for-this-test"

/** Against the real Keycloak with the realm we deploy, so its mappers, client and attribute rules are tested too. */
class KeycloakAccountsTest {
    private val accounts = KeycloakAccounts(AccountsProperties(url, "vivara", "tenant-service", PASSWORD))
    private val demo = ActorId.parse("${admin("/users?username=demo").list().single()["id"]}")

    private fun tenant() =
        Tenant(
            TenantId.new(),
            TenantName.of("Gym").shouldNotBeNull(),
            TenantType.GYM,
            Plan.STARTER,
            ZoneId.of("Europe/Madrid"),
            Language.SPANISH,
            TenantStatus.ACTIVE,
            Instant.EPOCH,
        )

    /** The access token [user] would get now. */
    private fun token(
        realm: String = "vivara",
        client: String = "vivara-web",
        user: String = "demo",
    ): Map<String, Any?> {
        val web = admin("/clients?clientId=$client", realm).list().single()["id"]
        val person = admin("/users?username=$user", realm).list().single()["id"]
        val path = "/clients/$web/evaluate-scopes/generate-example-access-token?scope=openid&userId=$person"
        return admin(path, realm).body<Map<String, Any?>>().shouldNotBeNull()
    }

    @Test
    fun `tokens carry the active tenant with its role, permissions, time zone and language`() {
        val (first, second) = tenant() to tenant()

        accounts.activate(demo, first, Role.CLIENT)
        accounts.activate(demo, second, Role.COACH)

        accounts.activeTenant(demo) shouldBe second.id
        val token = token()
        token["tid"] shouldBe "${second.id}"
        token["role"] shouldBe "COACH"
        token["perms"] shouldBe
            Role.COACH.permissions.map { it.value }
        token["tz"] shouldBe "Europe/Madrid"
        token["locale"] shouldBe "es"
        token["aud"].toString().contains("vivara-api") shouldBe true
        accounts.activeIn(second.id) shouldContainExactly listOf(demo)
        accounts.activeIn(first.id) shouldBe emptyList()
    }

    @Test
    fun `without an active tenant tokens name none, and the person keeps everything else`() {
        val before = admin("/users/$demo").body<Map<String, Any?>>().shouldNotBeNull() - "attributes"
        accounts.activate(demo, tenant(), Role.ADMIN)

        accounts.deactivate(demo)

        accounts.activeTenant(demo) shouldBe null
        listOf("tid", "role", "perms", "tz", "locale").forEach { (it in token()) shouldBe false }
        admin("/users/$demo").body<Map<String, Any?>>().shouldNotBeNull() - "attributes" shouldBe before
    }

    @Test
    fun `operators get the audience of the API and no tenant`() {
        val token = token("vivara-root", "vivara-root-web", "operator")

        token["aud"].toString().contains("vivara-api") shouldBe true
        token["iss"] shouldBe "$url/realms/vivara-root"
        ("tid" in token) shouldBe false
    }

    @Test
    fun `an account that is removed is gone, and removing it again is no failure`() {
        val name = "goes-${ActorId.new()}"
        create(name)
        val person = ActorId.parse("${admin("/users?username=$name").list().single()["id"]}")

        repeat(2) { accounts.remove(person) }

        admin("/users?username=$name").list() shouldBe emptyList()
    }

    @Test
    fun `an account that was deleted is nobody's problem`() {
        val nobody = ActorId.new()

        accounts.activeTenant(nobody) shouldBe null
        accounts.activate(nobody, tenant(), Role.ADMIN)
        accounts.deactivate(nobody)
    }

    @Test
    fun `an unreachable Keycloak or a refused login is a temporary problem that quotes no secret`() {
        val broken =
            listOf(
                AccountsProperties("http://localhost:1", "vivara", "tenant-service", PASSWORD),
                AccountsProperties(url, "vivara", "tenant-service", "another-secret"),
            )

        broken.forEach { properties ->
            val failure = shouldThrow<PlatformException> { KeycloakAccounts(properties).activeTenant(demo) }
            failure.code shouldBe PlatformErrors.UNAVAILABLE
            failure.stackTraceToString() shouldNotContain properties.clientSecret
            "$properties" shouldNotContain properties.clientSecret
        }
    }

    companion object {
        private val component = File("../../../deploy/components/keycloak/manifests")
        private val image = Regex("image: (\\S+)").find(File(component, "deployment.yaml").readText())
        private val keycloak =
            GenericContainer(image.shouldNotBeNull().groupValues[1])
                .withCommand("start-dev", "--import-realm")
                .withEnv(
                    mapOf(
                        "KC_BOOTSTRAP_ADMIN_USERNAME" to "admin",
                        "KC_BOOTSTRAP_ADMIN_PASSWORD" to PASSWORD,
                        "DEMO_PASSWORD" to PASSWORD,
                        "TENANT_SERVICE_SECRET" to PASSWORD,
                        "OPERATOR_PASSWORD" to PASSWORD,
                    ),
                ).apply {
                    for (realm in listOf("vivara-realm.json", "vivara-root-realm.json")) {
                        val file = MountableFile.forHostPath(File(component, realm).absolutePath, READABLE)
                        withCopyFileToContainer(file, "/opt/keycloak/data/import/$realm")
                    }
                }.withExposedPorts(PORT)
                .waitingFor(Wait.forHttp("/realms/vivara-root").forPort(PORT).withStartupTimeout(Duration.ofMinutes(3)))
                .apply { start() }
        private val url = "http://localhost:${keycloak.getMappedPort(PORT)}"
        private val http = RestClient.create(url)

        private const val PORT = 8080
        private const val READABLE = 420 // 0644

        private fun create(name: String) {
            http
                .post()
                .uri("/admin/realms/vivara/users")
                .headers { it.setBearerAuth(login()) }
                .body(mapOf("username" to name, "email" to "$name@example.com", "enabled" to true))
                .retrieve()
                .toBodilessEntity()
        }

        private fun login(): String {
            val form = LinkedMultiValueMap<String, String>()
            mapOf("grant_type" to "password", "client_id" to "admin-cli", "username" to "admin", "password" to PASSWORD)
                .forEach { (name, value) -> form.add(name, value) }
            val answer =
                http
                    .post()
                    .uri("/realms/master/protocol/openid-connect/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body<Map<String, Any?>>()
            return "${answer.shouldNotBeNull()["access_token"]}"
        }

        /** Asks as the administrator of this throw-away server. */
        private fun admin(
            path: String,
            realm: String = "vivara",
        ): RestClient.ResponseSpec =
            http
                .get()
                .uri("/admin/realms/$realm$path")
                .headers { it.setBearerAuth(login()) }
                .retrieve()

        private fun RestClient.ResponseSpec.list() = body<List<Map<String, Any?>>>().orEmpty()

        @JvmStatic
        @AfterAll
        fun stop() = keycloak.stop()
    }
}
