package io.github.adrianrevilla009.vivara.integration.bootstrap

import com.sun.net.httpserver.HttpServer
import io.github.adrianrevilla009.vivara.integration.application.KeyAccounts
import io.github.adrianrevilla009.vivara.integration.application.SigningSecret
import io.github.adrianrevilla009.vivara.integration.domain.ApiKey
import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringSerializer
import org.awaitility.kotlin.await
import org.awaitility.kotlin.untilAsserted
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
import java.net.InetSocketAddress
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/** The whole service on real PostgreSQL and Kafka, with a receiver that listens as a tool of a tenant would. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class IntegrationServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
        private val accounts: KnownKeys,
    ) {
        @TestConfiguration
        class Fakes {
            @Bean
            @Primary
            fun accounts() = KnownKeys()
        }

        class KnownKeys : KeyAccounts {
            val open = ConcurrentHashMap<String, Boolean>()

            override fun open(
                tenant: TenantId,
                key: ApiKey,
            ): String {
                open["${key.id}"] = true
                return "secret-of-${key.name}"
            }

            override fun close(key: ApiKeyId) {
                open.remove("$key")
            }

            override fun allow(
                key: ApiKeyId,
                isAllowed: Boolean,
            ) {
                open["$key"] = isAllowed
            }
        }

        private val tenant = "${UUID.randomUUID()}"
        private val ana = "${UUID.randomUUID()}"
        private val leo = "${UUID.randomUUID()}"

        private fun call(
            method: String,
            path: String,
            body: String? = null,
            claims: Map<String, Any> = mapOf("perms" to listOf("integrations:manage")),
            attempt: String = "${UUID.randomUUID()}",
        ): MockHttpServletResponse {
            val call =
                request(HttpMethod.valueOf(method), path)
                    .header("Authorization", "Bearer ${issuer.token(tenant, ana, claims)}")
                    .header("Idempotency-Key", attempt)
            body?.let { call.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(call).andReturn().response
        }

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        private fun items(path: String) = call("GET", path).json()["items"].values().toList()

        private fun send(
            topic: String,
            type: String,
            schema: String,
            fields: Map<String, Any?>,
        ): String {
            val codec = AvroEventCodec.load("events/$schema/v1")
            val event = GenericRecordBuilder(codec.schema)
            fields.forEach { (name, value) -> event.set(name, value) }
            val id = "${UUID.randomUUID()}"
            val record = ProducerRecord(topic, "key", codec.encode(event.build()))
            mapOf("id" to id, "tenant_id" to tenant, "type" to type)
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            producer.send(record).get()
            return id
        }

        private fun join(): String {
            val fields =
                mapOf(
                    "memberId" to "${UUID.randomUUID()}",
                    "personId" to leo,
                    "change" to "JOINED",
                    "role" to "CLIENT",
                    "occurredAt" to 1_000L,
                )
            return send("vivara.tenant.membership.v1", "MembershipChanged", "membership-changed", fields)
        }

        private fun eventually(assertion: () -> Unit) =
            await.atMost(Duration.ofSeconds(30)).untilAsserted { assertion() }

        @Test
        fun `a key is made, rests while the tenant is suspended, and ends`() {
            val request = """{"name":"Website","permissions":["members:read","classes:manage"]}"""
            val created = call("POST", "/v1/api-keys", request, attempt = "one-attempt")
            created.status shouldBe 201
            val id = created.json()["id"].asString()
            created.json()["clientId"].asString() shouldBe "vivara-key-$id"
            created.json()["clientSecret"].asString() shouldBe "secret-of-Website"
            call("POST", "/v1/api-keys", request, attempt = "one-attempt").contentAsString shouldBe
                created.contentAsString

            val shown = call("GET", "/v1/api-keys")
            shown.contentAsString shouldNotContain "secret"
            shown
                .json()["items"]
                .single()["permissions"]
                .values()
                .map { it.asString() } shouldBe listOf("members:read", "classes:manage")

            listOf("SUSPENDED" to false, "ACTIVE" to true).forEach { (status, open) ->
                val fields = mapOf("status" to status, "occurredAt" to 1_000L)
                send("vivara.tenant.tenant.v1", "TenantStatusChanged", "tenant-status-changed", fields)
                eventually { accounts.open[id] shouldBe open }
            }

            call("DELETE", "/v1/api-keys/$id").status shouldBe 204
            accounts.open[id] shouldBe null
            call("DELETE", "/v1/api-keys/$id").status shouldBe 404
        }

        @Test
        fun `a tool of the tenant hears of a new member`() {
            val url = "http://localhost:${receiver.address.port}/$tenant"
            val webhook =
                call("POST", "/v1/webhooks", """{"url":"$url","events":["member.changed"]}""").json()
            val event = join()
            eventually { heard.count { it["id"] == event } shouldBe 1 }

            val message = heard.first { it["id"] == event }
            JsonMapper().readTree(message["body"])["data"]["personId"].asString() shouldBe leo
            SigningSecret(webhook["secret"].asString()).sign(
                event,
                Instant.ofEpochSecond(message.getValue("at").toLong()),
                message.getValue("body"),
            ) shouldBe message["signature"]

            val path = "/v1/webhooks/${webhook["id"].asString()}"
            eventually { items("$path/deliveries").single()["state"].asString() shouldBe "ARRIVED" }
            val delivery = items("$path/deliveries").single()
            delivery["outcome"].asString() shouldBe "HTTP 200"
            delivery["nextAt"].isNull shouldBe true
            call("POST", "/v1/deliveries/${delivery["id"].asString()}/redelivery").status shouldBe 202
            eventually { heard.count { it["id"] == event } shouldBe 2 }

            call("POST", "$path/activation").status shouldBe 204
            items("/v1/webhooks").single()["on"].asBoolean() shouldBe true
            call("DELETE", path).status shouldBe 204
            items("/v1/webhooks").size shouldBe 0
        }

        @Test
        fun `only an administrator manages this, never a key itself`() {
            call("GET", "/v1/api-keys", claims = emptyMap()).status shouldBe 403
            val key =
                mapOf(
                    "perms" to listOf("integrations:manage"),
                    "key_of" to tenant,
                    "key_id" to "${UUID.randomUUID()}",
                )
            call("GET", "/v1/api-keys", claims = key).status shouldBe 403
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/integration/v1.yaml").readText()
            val paths = Yaml().load<Map<String, Map<String, Map<String, Any>>>>(document).getValue("paths")
            val documented =
                paths.flatMap { (path, methods) ->
                    (methods.keys - "parameters").map { "${it.uppercase()} $path" }
                }
            val offered =
                mappings.handlerMethods
                    .filterValues {
                        it.beanType.packageName.startsWith("io.github.adrianrevilla009.vivara")
                    }.keys
                    .flatMap { info ->
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it" } }
                    }

            offered shouldContainExactlyInAnyOrder documented
        }

        companion object {
            private val issuer = TestTokenIssuer()
            private val heard = ConcurrentLinkedQueue<Map<String, String>>()
            private val receiver =
                HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
                    createContext("/") { exchange ->
                        val headers = exchange.requestHeaders
                        heard +=
                            mapOf(
                                "id" to headers.getFirst("webhook-id"),
                                "at" to headers.getFirst("webhook-timestamp"),
                                "signature" to headers.getFirst("webhook-signature"),
                                "body" to exchange.requestBody.readAllBytes().decodeToString(),
                            )
                        exchange.sendResponseHeaders(200, -1)
                        exchange.close()
                    }
                    start()
                }
            private val producer by lazy {
                KafkaProducer(
                    mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers),
                    StringSerializer(),
                    ByteArraySerializer(),
                )
            }

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }
                mapOf(
                    "KEYCLOAK_URL" to "http://localhost:1",
                    "KEYCLOAK_CLIENT_ID" to "integration-service",
                    "KEYCLOAK_CLIENT_SECRET" to "secret",
                    "WEBHOOK_TRUSTED_HOSTS" to "localhost",
                    "vivara.webhooks.every" to "PT0.2S",
                ).forEach { (name, value) -> registry.add(name) { value } }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                producer.close()
                receiver.stop(0)
                issuer.close()
            }
        }
    }
