package io.github.adrianrevilla009.vivara.notification.bootstrap

import io.github.adrianrevilla009.vivara.notification.adapters.inbound.PushSettings
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.testing.containers.OutboxRelay
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringSerializer
import org.awaitility.kotlin.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.core.io.FileSystemResource
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.yaml.snakeyaml.Yaml
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID

/** The whole service on real PostgreSQL and Kafka, with a mail server that breaks down. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class NotificationServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val transaction: TenantTransaction,
        private val jdbc: JdbcOperations,
        private val push: PushSettings,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private val tenant = UUID.randomUUID().toString()
        private val ana = UUID.randomUUID().toString()
        private val address = "$ana@example.com"
        private val booking = UUID.randomUUID().toString()
        private val kafka =
            KafkaTemplate(
                DefaultKafkaProducerFactory(
                    mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers),
                    StringSerializer(),
                    ByteArraySerializer(),
                ),
            )

        private fun call(
            method: String,
            path: String,
            body: String? = null,
        ): MockHttpServletResponse {
            val token =
                if ("/root/" in path) {
                    root.token(null, ana)
                } else {
                    issuer.token(tenant, ana, mapOf("email" to address, "email_verified" to true))
                }
            val call = request(HttpMethod.valueOf(method), path).header("Authorization", "Bearer $token")
            body?.let { call.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(call).andReturn().response
        }

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        private fun introduce() {
            val body = """{"language":"en","timeZone":"Europe/Madrid"}"""
            call("PUT", "/v1/me/contact", body).status shouldBe 204
            val awake = """{"email":true,"push":true,"quietHours":null,"remindHoursBefore":1}"""
            call("PUT", "/v1/me/preferences", awake).status shouldBe 204
        }

        private fun announce(
            change: String,
            revision: Long,
            startsIn: Duration = Duration.ofDays(2),
        ) {
            val codec = AvroEventCodec.load("events/booking-changed/v1")
            val start = Instant.now() + startsIn
            val event =
                GenericRecordBuilder(codec.schema)
                    .set("bookingId", booking)
                    .set("revision", revision)
                    .set("change", change)
                    .set("status", "BOOKED")
                    .set("personId", ana)
                    .set("classId", UUID.randomUUID().toString())
                    .set("className", "Yoga")
                    .set("place", "Centro")
                    .set("timeZone", "Europe/Madrid")
                    .set("startsAt", start.toEpochMilli())
                    .set("endsAt", start.toEpochMilli() + 1)
                    .set("occurredAt", 1L)
                    .build()
            val record = ProducerRecord("vivara.booking.booking.v1", booking, codec.encode(event))
            mapOf("id" to UUID.randomUUID().toString(), "tenant_id" to tenant, "type" to "BookingChanged")
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            kafka.send(record).get()
        }

        private fun mails() = mailServer.mails.filter { address in it }.map { it.lines().first { "Subject:" in it } }

        /** One message by email, as the table knows it. */
        private fun mail(kind: String) =
            transaction.execute(TenantId.parse(tenant)) {
                jdbc.queryForList(
                    "SELECT id, state, attempts FROM message WHERE channel = 'EMAIL' AND kind = ?",
                    kind,
                )
            }

        private fun hurry() =
            transaction.execute(TenantId.parse(tenant)) {
                jdbc.update("UPDATE message SET next_at = now() WHERE state = 'PENDING' AND kind = 'CONFIRMED'")
            }

        /** What is not there yet is no failure: a check may look for the only one of something. */
        private fun eventually(check: () -> Unit) =
            await.atMost(Duration.ofSeconds(30)).ignoreExceptions().untilAsserted(check)

        @Test
        fun `a reminder comes on time`() {
            introduce()
            announce("BOOKED", 1, startsIn = Duration.ofHours(1) + Duration.ofSeconds(12))

            eventually {
                mails() shouldContainExactly
                    listOf("Subject: Booking confirmed: Yoga", "Subject: Reminder: Yoga")
            }
        }

        @Test
        fun `what a broken mail server refused arrives when it is back, or an operator sends it again`() {
            introduce()
            mailServer.isDown = true
            try {
                announce("BOOKED", 1)
                eventually { mail("CONFIRMED").single()["attempts"] shouldBe 1 }
                eventually { hurry().also { mail("CONFIRMED").single()["state"] shouldBe "FAILED" } }
            } finally {
                mailServer.isDown = false
            }
            mails() shouldBe emptyList()
            val id = mail("CONFIRMED").single()["id"].toString()
            val failed = call("GET", "/v1/root/failed-messages").json()["items"].values().map { it["id"].asString() }
            failed.count { it == id } shouldBe 1

            call("POST", "/v1/root/failed-messages/$id/retry").status shouldBe 204
            // The records of what the operator saw and did leave for the audit service.
            relay.forward() shouldBe 2

            eventually { mails() shouldContainExactly listOf("Subject: Booking confirmed: Yoga") }
        }

        @Test
        fun `a cancelled class cancels its reminder, whatever is repeated`() {
            introduce()
            announce("BOOKED", 1)
            announce("CLASS_CANCELLED", 2)
            announce("BOOKED", 1)
            // Same topic and key, so what comes before it has been heard when this one is.
            announce("CLASS_CANCELLED", 3)

            eventually { mail("CLASS_CANCELLED").size shouldBe 2 }
            eventually { mail("CLASS_CANCELLED").last()["state"] shouldBe "SENT" }
            mail("REMINDER").map { it["state"] } shouldContainExactly listOf("CANCELLED")
        }

        @Test
        fun `another tenant sees nothing`() {
            introduce()
            val text = Base64.getUrlEncoder().withoutPadding()
            val auth = text.encodeToString(ByteArray(16))
            val body =
                """{"endpoint":"https://${push.hosts.first { '*' !in it }}/a",
                    "keys":{"p256dh":"${push.publicKey}","auth":"$auth"}}"""
            call("PUT", "/v1/me/push-subscriptions", body).status shouldBe 200
            announce("WAITING", 1)
            announce("BOOKED", 2)
            eventually { mail("CONFIRMED").size shouldBe 1 }

            fun rows(tenant: TenantId) =
                transaction.execute(tenant) {
                    listOf("contact", "subscription", "booking", "message")
                        .map { checkNotNull(jdbc.queryForObject("SELECT count(*) FROM $it", Int::class.java)) }
                }
            rows(TenantId.parse(tenant)).none { it == 0 } shouldBe true
            rows(TenantId.new()).all { it == 0 } shouldBe true
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val paths =
                FileSystemResource("../../../contracts/openapi/notification/v1.yaml")
                    .inputStream
                    .use { Yaml().load<Map<String, Map<String, Map<String, Any>>>>(it) }["paths"]
                    .orEmpty()
            val documented =
                paths.flatMap { (path, operations) ->
                    operations.keys.filter { it in METHODS }.map { "${it.uppercase()} $path" }
                }
            val offered =
                mappings.handlerMethods
                    .filterValues {
                        it.beanType.packageName.startsWith(
                            "io.github.adrianrevilla009.vivara.notification",
                        )
                    }.keys
                    .flatMap { info ->
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it" } }
                    }

            offered.sorted() shouldBe documented.sorted()
            call("GET", "/v1/push-key").contentAsString shouldContain push.publicKey
        }

        companion object {
            private val METHODS = setOf("get", "post", "put", "patch", "delete")
            private val issuer = TestTokenIssuer()
            private val root = TestTokenIssuer("https://auth.test/realms/root")
            private val mailServer = MailServer()
            private val relay = OutboxRelay()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register, root::registerRoot)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }
                val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
                val pair = keys.generateKeyPair()
                registry.add("PUSH_PRIVATE_KEY") { Base64.getEncoder().encodeToString(pair.private.encoded) }
                // The encoded key ends with its point.
                registry.add("PUSH_PUBLIC_KEY") {
                    Base64
                        .getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                            pair.public.encoded
                                .takeLast(65)
                                .toByteArray(),
                        )
                }
                registry.add("SMTP_HOST") { "localhost" }
                registry.add("SMTP_PORT") { mailServer.port }
                registry.add("APP_URL") { "https://app.test" }
                registry.add("vivara.sending.every") { "PT0.3S" }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                issuer.close()
                root.close()
                mailServer.close()
                relay.close()
            }
        }
    }
