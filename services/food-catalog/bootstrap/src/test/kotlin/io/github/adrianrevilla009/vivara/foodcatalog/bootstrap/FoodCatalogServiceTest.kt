package io.github.adrianrevilla009.vivara.foodcatalog.bootstrap

import io.github.adrianrevilla009.vivara.foodcatalog.adapters.inbound.FoodsLoadedListener
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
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
import org.springframework.core.io.FileSystemResource
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.yaml.snakeyaml.Yaml
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.util.UUID

/** The whole service on real PostgreSQL and Kafka. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class FoodCatalogServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private val tenant = UUID.randomUUID().toString()
        private val user = UUID.randomUUID().toString()

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        private fun call(
            request: MockHttpServletRequestBuilder,
            tenant: String = this.tenant,
            user: String = this.user,
            permissions: List<String> = emptyList(),
        ): MockHttpServletResponse =
            mvc
                .perform(
                    request.header(
                        "Authorization",
                        "Bearer ${issuer.token(tenant, user, mapOf("perms" to permissions))}",
                    ),
                ).andReturn()
                .response

        private fun add(
            name: String,
            key: String = UUID.randomUUID().toString(),
            more: String = "",
        ) = call(
            post("/v1/foods")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"$name","nutrition":{"energyKcal":90.5}$more}""")
                .header("Idempotency-Key", key),
        )

        private fun found(
            text: String,
            tenant: String = this.tenant,
        ) = call(get("/v1/foods").param("q", text), tenant).json()["items"].values().map { it["name"].asString() }

        @Test
        fun `a food is added, found by name and barcode, and removed`() {
            val added = add("Fabada casera", more = ""","barcode":"8480000109262"""")
            val id = added.json()["id"].asString()

            added.status shouldBe 201
            call(get("/v1/foods/$id")).json()["nutrition"]["energyKcal"].asString() shouldBe "90.5"
            found("fabada") shouldContainExactly listOf("Fabada casera")
            call(get("/v1/barcodes/8480000109262")).json()["id"].asString() shouldBe id
            call(delete("/v1/foods/$id")).status shouldBe 204
            call(get("/v1/foods/$id")).status shouldBe 404
        }

        @Test
        fun `a loaded batch can be found by everybody`() {
            val codec = AvroEventCodec.load("events/foods-loaded/v1")
            val foodSchema =
                codec.schema
                    .getField("foods")
                    .schema()
                    .elementType
            val food =
                GenericRecordBuilder(foodSchema)
                    .set("sourceId", "1")
                    .set("name", "Quinoa, cooked")
                    .set("nutrition", mapOf("energyKcal" to "120"))
                    .build()
            val event =
                GenericRecordBuilder(codec.schema)
                    .set("source", "USDA")
                    .set("loadedAt", 1L)
                    .set("foods", listOf(food))
                    .build()
            val record = ProducerRecord<String, ByteArray>(FoodsLoadedListener.TOPIC, "1", codec.encode(event))
            mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to "${TenantId.PLATFORM}", "type" to "FoodsLoaded")
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }

            KafkaProducer(
                mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers),
                StringSerializer(),
                ByteArraySerializer(),
            ).use { it.send(record).get() }

            await.atMost(Duration.ofSeconds(30)).untilAsserted {
                found("quinoa", "${UUID.randomUUID()}") shouldContainExactly listOf("Quinoa, cooked")
            }
        }

        @Test
        fun `another tenant sees nothing of it`() {
            val id = add("Secret stew").json()["id"].asString()
            val other = UUID.randomUUID().toString()

            found("secret", other).shouldBeEmpty()
            call(get("/v1/foods/$id"), other).status shouldBe 404
            call(delete("/v1/foods/$id"), other).status shouldBe 404
            found("secret") shouldContainExactly listOf("Secret stew")
        }

        @Test
        fun `staff share a food, colleagues see it and cannot remove it`() {
            val secret = add("Private soup").json()["id"].asString()
            val shared =
                call(
                    post("/v1/foods")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""{"name":"House soup","nutrition":{"energyKcal":40},"shared":true}""")
                        .header("Idempotency-Key", "share-house-soup"),
                    permissions = listOf("foods:manage"),
                ).json()["id"].asString()
            val colleague = UUID.randomUUID().toString()

            call(get("/v1/foods/$shared"), user = colleague).status shouldBe 200
            call(get("/v1/foods/$secret"), user = colleague).status shouldBe 404
            call(delete("/v1/foods/$shared"), user = colleague).status shouldBe 403
            call(delete("/v1/foods/$shared"), permissions = listOf("foods:manage")).status shouldBe 204
        }

        @Test
        fun `repeating a request adds one food, and sharing needs a permission`() {
            val key = UUID.randomUUID().toString()

            add("Paella", key).json()["id"] shouldBe add("Paella", key).json()["id"]
            add("Other", key).status shouldBe 409
            found("paella").size shouldBe 1
            add("House paella", more = ""","shared":true""").status shouldBe 403
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val paths =
                FileSystemResource("../../../contracts/openapi/food-catalog/v1.yaml")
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
                            "io.github.adrianrevilla009.vivara.foodcatalog",
                        )
                    }.keys
                    .flatMap { info ->
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it" } }
                    }

            offered.sorted() shouldBe documented.sorted()
        }

        @Test
        fun `health probes are public`() {
            listOf("liveness", "readiness").forEach {
                mvc
                    .perform(get("/actuator/health/$it"))
                    .andReturn()
                    .response.status shouldBe 200
            }
        }

        companion object {
            private val METHODS = setOf("get", "post", "put", "patch", "delete")
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register).forEach { register ->
                    register { name, value -> registry.add(name, value) }
                }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                issuer.close()
            }
        }
    }
