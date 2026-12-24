package io.github.adrianrevilla009.vivara.tenant.bootstrap

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.platform.privacy.ErasureAnswer
import io.github.adrianrevilla009.vivara.platform.privacy.PrivacyMessages
import io.github.adrianrevilla009.vivara.platform.security.OpenToKeys
import io.github.adrianrevilla009.vivara.platform.testing.containers.OutboxRelay
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.github.adrianrevilla009.vivara.tenant.application.Accounts
import io.github.adrianrevilla009.vivara.tenant.application.InvitationMail
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.yaml.snakeyaml.Yaml
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The whole service on real PostgreSQL and Kafka. Mails end in [Mailbox] instead of a mail server. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class TenantServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val mailbox: Mailbox,
        private val accounts: InMemoryAccounts,
        private val erasure: ErasableData,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        class Mailbox {
            val tokens = mutableListOf<String>()
        }

        @TestConfiguration
        class CaughtMail {
            @Bean
            fun mailbox() = Mailbox()

            @Bean
            @Primary
            fun mail(mailbox: Mailbox) = InvitationMail { _, _, token -> mailbox.tokens += token.reveal() }

            @Bean
            @Primary
            fun accounts() = InMemoryAccounts()
        }

        class InMemoryAccounts : Accounts {
            val active = ConcurrentHashMap<ActorId, Pair<TenantId, Role>>()

            override fun activeTenant(person: ActorId) = active[person]?.first

            override fun activate(
                person: ActorId,
                tenant: Tenant,
                role: Role,
            ) {
                active[person] = tenant.id to role
            }

            override fun deactivate(person: ActorId) {
                active.remove(person)
            }

            override fun remove(person: ActorId) = deactivate(person)

            override fun activeIn(tenant: TenantId) = active.filterValues { it.first == tenant }.keys.toList()
        }

        private val operator = root.token(null, UUID.randomUUID().toString())

        /** Someone with an account; [tenant] is the active one in their token. */
        private data class Person(
            val address: String,
            val id: String = UUID.randomUUID().toString(),
            val tenant: String? = null,
        ) {
            val token = issuer.token(tenant, id, mapOf("email" to address, "email_verified" to true))
        }

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        private fun call(
            token: String,
            method: String,
            path: String,
            body: String? = null,
        ): MockHttpServletResponse =
            mvc
                .perform(
                    request(HttpMethod.valueOf(method), path)
                        .header("Authorization", "Bearer $token")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .apply { body?.let { contentType(MediaType.APPLICATION_JSON).content(it) } },
                ).andReturn()
                .response

        private fun accept(person: Person): Person {
            val joined =
                call(person.token, "POST", "/v1/invitations/accept", """{"token":"${mailbox.tokens.last()}"}""").json()
            return person.copy(tenant = joined["tenantId"].asString())
        }

        private fun newTenant(adminAddress: String): Person {
            val body =
                """{"name":"Gym","type":"GYM","plan":"STARTER","timeZone":"Europe/Madrid","locale":"es",""" +
                    """"adminEmail":"$adminAddress"}"""
            call(operator, "POST", "/v1/root/tenants", body).status shouldBe 201
            return accept(Person(adminAddress))
        }

        private fun invite(
            by: Person,
            address: String,
            role: String,
        ) = call(by.token, "POST", "/v1/invitations", """{"email":"$address","role":"$role"}""")

        private fun roles(of: Person) =
            call(of.token, "GET", "/v1/members").json()["items"].values().map { it["role"].asString() }

        @Test
        fun `from an operator's click to a client of the gym`() {
            relay.forward()
            val admin = newTenant("admin@example.com")
            invite(admin, "ana@example.com", "CLIENT").status shouldBe 201

            val ana = accept(Person("ana@example.com"))

            roles(admin) shouldContainExactly listOf("ADMIN", "CLIENT")
            call(ana.token, "GET", "/v1/tenant").json()["me"]["role"].asString() shouldBe "CLIENT"
            call(ana.token, "GET", "/v1/members").status shouldBe 403
            // Created, two people joined; and in the trail: created, two invitations, two people joined.
            relay.forward() shouldBe 3 + 5
        }

        @Test
        fun `whoever is erased leaves their tenants`() {
            val admin = newTenant("admin@example.com")
            invite(admin, "ana@example.com", "COACH")
            val ana = accept(Person("ana@example.com"))
            call(ana.token, "GET", "/v1/me/data").json()["sections"]["memberships"][0]["tenant"].asString() shouldBe
                "Gym"

            erasure.erase(
                ActorId.parse(ana.id),
                PrivacyMessages.answer(
                    UUID.randomUUID(),
                    ErasureAnswer(UUID.randomUUID(), ActorId.parse(ana.id), "tenant", 1),
                    Instant.now(),
                ),
            )

            roles(admin) shouldContainExactly listOf("ADMIN")
            call(ana.token, "GET", "/v1/me/data").contentAsString shouldBe """{"service":"tenant","sections":{}}"""
        }

        @Test
        fun `one tenant cannot see or touch another through the API`() {
            val north = newTenant("north@example.com")
            val south = newTenant("south@example.com")
            invite(north, "ana@example.com", "CLIENT")
            val invitation = call(north.token, "GET", "/v1/invitations").json()["items"][0]["id"].asString()
            val member = call(north.token, "GET", "/v1/members").json()["items"][0]["id"].asString()

            call(south.token, "GET", "/v1/members").json()["items"].size() shouldBe 1
            call(south.token, "GET", "/v1/invitations").json()["items"].size() shouldBe 0
            call(south.token, "DELETE", "/v1/invitations/$invitation").status shouldBe 404
            call(south.token, "DELETE", "/v1/members/$member").status shouldBe 404
            call(south.token, "PUT", "/v1/members/$member/role", """{"role":"CLIENT"}""").status shouldBe 404
            // A token that names a tenant its owner is no member of, should one ever be issued.
            val intruder = south.copy(tenant = north.tenant)
            listOf("/v1/tenant", "/v1/members", "/v1/invitations").forEach {
                call(intruder.token, "GET", it).status shouldBe 403
            }
            roles(north) shouldContainExactly listOf("ADMIN")
        }

        @Test
        fun `an operator suspends a tenant and nobody gets in`() {
            val admin = newTenant("admin@example.com")

            val status = call(operator, "PUT", "/v1/root/tenants/${admin.tenant}/status", """{"status":"SUSPENDED"}""")

            status.status shouldBe 204
            call(admin.token, "GET", "/v1/tenant").status shouldBe 403
            call(operator, "GET", "/v1/root/tenants").json()["items"][0]["status"].asString() shouldBe "SUSPENDED"
        }

        @Test
        fun `what tokens say follows a switch at once and a change by others soon after`() {
            val admin = newTenant("admin@example.com")
            invite(admin, "ana@example.com", "COACH")
            val ana = accept(Person("ana@example.com"))
            val said = { accounts.active[ActorId.parse(ana.id)]?.second }

            call(ana.token, "GET", "/v1/me/tenants").json()["items"][0]["id"].asString() shouldBe ana.tenant
            call(ana.token, "PUT", "/v1/me/active-tenant", """{"tenantId":"${ana.tenant}"}""").status shouldBe 204
            said() shouldBe Role.COACH

            val member = call(ana.token, "GET", "/v1/tenant").json()["me"]["memberId"].asString()
            call(admin.token, "PUT", "/v1/members/$member/role", """{"role":"CLIENT"}""").status shouldBe 204
            relay.forward()
            await().untilAsserted { said() shouldBe Role.CLIENT }

            call(operator, "PUT", "/v1/root/tenants/${admin.tenant}/status", """{"status":"SUSPENDED"}""")
            relay.forward()
            await().untilAsserted { said() shouldBe null }
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/tenant/v1.yaml").readText()
            val documented =
                Yaml()
                    .load<Map<String, Map<String, Map<String, Any>>>>(document)
                    .getValue("paths")
                    .flatMap { (path, operations) ->
                        operations.map { (method, operation) ->
                            "${method.uppercase()} $path" +
                                if ((operation as Map<*, *>)["x-api-key"] == true) " for keys" else ""
                        }
                    }
            val offered =
                mappings.handlerMethods
                    .filterValues { it.beanType.packageName.startsWith("io.github.adrianrevilla009.vivara") }
                    .flatMap { (info, handler) ->
                        val keys = if (handler.hasMethodAnnotation(OpenToKeys::class.java)) " for keys" else ""
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it$keys" } }
                    }

            offered shouldContainExactlyInAnyOrder documented
        }

        @Test
        fun `an error is a problem document`() {
            val stranger = Person("eve@example.com", tenant = UUID.randomUUID().toString())

            call(stranger.token, "GET", "/v1/tenant").contentAsString shouldContain "platform.forbidden"
        }

        companion object {
            private val issuer = TestTokenIssuer()
            private val root = TestTokenIssuer("https://auth.test/realms/root")
            private val relay = OutboxRelay()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register, root::registerRoot)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }
                mapOf(
                    "SMTP_HOST" to "localhost",
                    "SMTP_PORT" to "25",
                    "APP_URL" to "https://app.test",
                    "KEYCLOAK_URL" to "http://localhost:1",
                    "KEYCLOAK_CLIENT_SECRET" to "x",
                ).forEach { (name, value) -> registry.add(name) { value } }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                relay.close()
                issuer.close()
                root.close()
            }
        }
    }
