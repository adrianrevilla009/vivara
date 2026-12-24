package io.github.adrianrevilla009.vivara.videosessions.bootstrap

import com.sun.net.httpserver.HttpServer
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.platform.privacy.ErasureAnswer
import io.github.adrianrevilla009.vivara.platform.privacy.PrivacyMessages
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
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
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

private const val APPOINTMENTS = "/v1/appointments"

/** The whole service on real PostgreSQL and Kafka, with a web server in the place of the video server. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class VideoSessionsServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val erasure: ErasableData,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private val tenant = "${UUID.randomUUID()}"
        private val eva = "${UUID.randomUUID()}"
        private val leo = "${UUID.randomUUID()}"

        private fun call(
            method: String,
            path: String,
            body: String? = null,
            person: String = leo,
        ): MockHttpServletResponse {
            val perms = if (person == eva) listOf("appointments:manage") else emptyList()
            val name = if (person == eva) "Eva" else "Leo"
            val token = issuer.token(tenant, person, mapOf("perms" to perms, "name" to name))
            val call =
                request(HttpMethod.valueOf(method), path)
                    .header("Authorization", "Bearer $token")
                    .header("Idempotency-Key", "${UUID.randomUUID()}")
            body?.let { call.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(call).andReturn().response
        }

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        private fun send(
            topic: String,
            type: String,
            schema: String,
            tenant: String,
            fields: Map<String, Any?>,
        ) {
            val event = GenericRecordBuilder(AvroEventCodec.load("events/$schema/v1").schema)
            fields.forEach { (name, value) -> event.set(name, value) }
            val record = ProducerRecord(topic, "key", AvroEventCodec.load("events/$schema/v1").encode(event.build()))
            mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to tenant, "type" to type)
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            producer.send(record).get()
        }

        private fun eventually(assertion: () -> Unit) =
            await.atMost(Duration.ofSeconds(30)).untilAsserted { assertion() }

        private fun offer() = call("PUT", "/v1/me/offer", OFFER, eva).status shouldBe 204

        @Test
        fun `from an offer over a session to a summary`() {
            offer()
            // Soon enough for the room to open at once.
            val start = Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.SECONDS)
            val booked = call("POST", "/v1/me/clients/$leo/appointments", """{"name":"Leo","startsAt":"$start"}""", eva)
            val here = "$APPOINTMENTS/${booked.json()["id"].asString()}"

            call("PUT", "$here/answers", ANSWERS).contentAsString shouldContain "video-sessions.consent-needed"
            val consent = mapOf("personId" to leo, "purpose" to "HEALTH_DATA", "version" to 1, "occurredAt" to 1_000L)
            send("vivara.identity.user.v1", "ConsentGranted", "consent-granted", "${TenantId.PLATFORM}", consent)
            eventually { call("PUT", "$here/answers", ANSWERS).status shouldBe 204 }

            call("POST", "$here/ticket").json()["ticket"].isNull shouldBe true
            call("POST", "$here/opening", person = eva).status shouldBe 204
            call("POST", "$here/ticket").json()["ticket"]["url"].asString() shouldBe "wss://video"
            call("POST", "$here/end", person = eva).status shouldBe 204
            asked.toList() shouldContainExactly listOf("CreateRoom", "DeleteRoom")
            call("POST", "$here/ticket").status shouldBe 409

            call("PUT", "$here/note", """{"text":"Tired"}""", eva).status shouldBe 204
            call("GET", "$here/note").status shouldBe 404
            call("PUT", "$here/summary", """{"text":"Sleep","shared":true}""", eva).status shouldBe 204
            call("GET", "$here/summary").json()["text"].asString() shouldBe "Sleep"
            call("GET", here, person = "${UUID.randomUUID()}").status shouldBe 404
        }

        @Test
        fun `whoever leaves is offered and expected no more`() {
            offer()
            val slot = call("GET", "/v1/professionals/$eva/slots").json()["items"][0].asString()
            val id =
                call(
                    "POST",
                    APPOINTMENTS,
                    """{"professionalId":"$eva","startsAt":"$slot"}""",
                ).json()["id"].asString()

            val gone =
                mapOf(
                    "memberId" to "${UUID.randomUUID()}",
                    "personId" to eva,
                    "change" to "REMOVED",
                    "role" to "COACH",
                    "occurredAt" to System.currentTimeMillis(),
                )
            send("vivara.tenant.membership.v1", "MembershipChanged", "membership-changed", tenant, gone)

            eventually { call("GET", "$APPOINTMENTS/$id").json()["status"].asString() shouldBe "CANCELLED" }
            call("GET", "/v1/professionals").json()["items"].isEmpty shouldBe true
            call("PUT", "/v1/me/offer", OFFER, eva).status shouldBe 403
        }

        @Test
        fun `the client of a professional who is erased sees the appointment cancelled, without a name`() {
            offer()
            val slot = call("GET", "/v1/professionals/$eva/slots").json()["items"][0].asString()
            val wanted = """{"professionalId":"$eva","startsAt":"$slot"}"""
            val id = call("POST", APPOINTMENTS, wanted).json()["id"].asString()

            val wish = ErasureAnswer(UUID.randomUUID(), ActorId.parse(eva), "video-sessions", 1)
            erasure.erase(wish.person, PrivacyMessages.answer(UUID.randomUUID(), wish, Instant.now()))

            val left = call("GET", "$APPOINTMENTS/$id")
            left.json()["status"].asString() shouldBe "CANCELLED"
            left.contentAsString shouldNotContain eva
            call("GET", "/v1/professionals").json()["items"].isEmpty shouldBe true
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/video-sessions/v1.yaml").readText()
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
            private const val ANSWERS = """{"answers":["Nuts"]}"""
            private val OFFER =
                listOf("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY")
                    .joinToString(
                        prefix = """{"title":"Nutrition","minutes":30,"pause":0,"timeZone":"Europe/Madrid","hours":[""",
                        postfix = """],"questions":["Allergies?"]}""",
                    ) { """{"day":"$it","from":"08:00","to":"20:00"}""" }
            private val issuer = TestTokenIssuer()
            private val asked = CopyOnWriteArrayList<String>()
            private val producer by lazy {
                KafkaProducer(
                    mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers),
                    StringSerializer(),
                    ByteArraySerializer(),
                )
            }
            private val video =
                HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
                    createContext("/twirp/livekit.RoomService/") { exchange ->
                        asked += exchange.requestURI.path.substringAfterLast('/')
                        exchange.sendResponseHeaders(200, -1)
                        exchange.close()
                    }
                    start()
                }

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }
                registry.add("LIVEKIT_URL") { "http://127.0.0.1:${video.address.port}" }
                registry.add("LIVEKIT_PUBLIC_URL") { "wss://video" }
                registry.add("LIVEKIT_API_KEY") { "vivara" }
                registry.add("LIVEKIT_API_SECRET") { "a-secret-for-tests-of-32-letters-or-more" }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                producer.close()
                issuer.close()
                video.stop(0)
            }
        }
    }
