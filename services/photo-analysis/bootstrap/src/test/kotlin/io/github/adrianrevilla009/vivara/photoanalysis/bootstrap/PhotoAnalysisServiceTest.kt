package io.github.adrianrevilla009.vivara.photoanalysis.bootstrap

import com.sun.net.httpserver.HttpServer
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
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
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO

private const val ANALYSES = "/v1/analyses"

/** The whole service on real PostgreSQL and Kafka, with a web server in the place of the model. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class PhotoAnalysisServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private val tenant = "${UUID.randomUUID()}"
        private val ana = "${UUID.randomUUID()}"

        private fun call(
            method: String,
            path: String,
            body: ByteArray? = null,
            type: MediaType = MediaType.APPLICATION_JSON,
            person: String = ana,
        ): MockHttpServletResponse =
            mvc
                .perform(
                    request(HttpMethod.valueOf(method), path)
                        .header("Authorization", "Bearer ${issuer.token(tenant, person, emptyMap())}")
                        .header("Idempotency-Key", "${UUID.randomUUID()}")
                        .apply { body?.let { contentType(type).content(it) } },
                ).andReturn()
                .response

        private fun photo() = call("POST", "/v1/photos?language=en", PHOTO, MediaType.IMAGE_PNG)

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        private fun send(
            topic: String,
            type: String,
            schema: String,
            tenant: String,
            fields: Map<String, Any?>,
        ) {
            val codec = AvroEventCodec.load("events/$schema/v1")
            val event =
                GenericRecordBuilder(codec.schema).apply {
                    fields.forEach { (name, value) ->
                        set(name, value)
                    }
                }
            val record = ProducerRecord(topic, "key", codec.encode(event.build()))
            mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to tenant, "type" to type)
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            producer.send(record).get()
        }

        /** What the identity service publishes when somebody answers. */
        private fun answer(
            type: String,
            schema: String,
            at: Long,
        ) = send(
            "vivara.identity.user.v1",
            type,
            schema,
            "${TenantId.PLATFORM}",
            mapOf("personId" to ana, "purpose" to "HEALTH_DATA", "version" to 1, "occurredAt" to at),
        )

        private fun eventually(assertion: () -> Unit) =
            await.atMost(Duration.ofSeconds(30)).untilAsserted { assertion() }

        @Test
        fun `a photo becomes candidates, a sentence corrects them, the verdict is kept`() {
            photo().run {
                status shouldBe 403
                contentAsString shouldContain "photo-analysis.consent-needed"
            }
            answer("ConsentGranted", "consent-granted", 1_000)
            eventually { photo().status shouldBe 202 }

            val id = photo().json()["id"].asString()
            eventually { call("GET", "$ANALYSES/$id").json()["state"].asString() shouldBe "READ" }
            call("GET", "$ANALYSES/$id").json()["candidates"][0]["name"].asString() shouldBe "Egg"
            call("GET", "$ANALYSES/$id", person = "${UUID.randomUUID()}").status shouldBe 404

            val words = """{"text":"it was bread","after":"$id"}""".toByteArray()
            val next = call("POST", "/v1/sentences?language=en", words).json()["id"].asString()
            eventually { call("GET", "$ANALYSES/$next").json()["state"].asString() shouldBe "READ" }
            val eaten = """{"eaten":[{"candidate":0,"name":"Egg","grams":70}]}""".toByteArray()
            call("PUT", "$ANALYSES/$next/verdict", eaten).status shouldBe 204

            // The second photo was the first one again, so at most two were paid.
            call("GET", "/v1/allowance").json()["leftThisMonth"].asInt() shouldBe 100 - asked.get()
            send(
                "vivara.tenant.tenant.v1",
                "EntitlementsChanged",
                "entitlements-changed",
                tenant,
                mapOf("plan" to "GROWTH", "occurredAt" to 1_000L),
            )
            eventually { call("GET", "/v1/allowance").json()["leftThisMonth"].asInt() shouldBe 2_000 - asked.get() }

            answer("ConsentWithdrawn", "consent-withdrawn", 2_000)
            eventually { call("GET", "$ANALYSES/$id").status shouldBe 404 }
            photo().status shouldBe 403
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/photo-analysis/v1.yaml").readText()
            val paths = Yaml().load<Map<String, Map<String, Map<String, Any>>>>(document).getValue("paths")
            val documented =
                paths.flatMap { (path, methods) ->
                    (methods.keys - "parameters").map { "${it.uppercase()} $path" }
                }
            val offered =
                mappings.handlerMethods
                    .filterValues {
                        it.beanType.packageName.startsWith(
                            "io.github.adrianrevilla009.vivara.photoanalysis",
                        )
                    }.keys
                    .flatMap { info ->
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it" } }
                    }

            offered shouldContainExactlyInAnyOrder documented
        }

        companion object {
            private val issuer = TestTokenIssuer()
            private val asked = AtomicInteger()
            private val PHOTO =
                ByteArrayOutputStream()
                    .also { ImageIO.write(BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB), "png", it) }
                    .toByteArray()
            private val producer by lazy {
                KafkaProducer(
                    mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers),
                    StringSerializer(),
                    ByteArraySerializer(),
                )
            }
            private val model =
                HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
                    createContext("/api/chat") { exchange ->
                        asked.incrementAndGet()
                        val foods = """{\"foods\":[{\"name\":\"Egg\",\"grams\":60,\"confidence\":90}]}"""
                        val body = """{"message":{"content":"$foods"},"done_reason":"stop"}""".toByteArray()
                        exchange.responseHeaders.add("Content-Type", "application/json")
                        exchange.sendResponseHeaders(200, body.size.toLong())
                        exchange.responseBody.use { it.write(body) }
                    }
                    start()
                }

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }
                registry.add("MODEL_URL") { "http://127.0.0.1:${model.address.port}" }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                producer.close()
                issuer.close()
                model.stop(0)
            }
        }
    }
