package io.github.adrianrevilla009.vivara.nutrition.bootstrap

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
import java.io.File
import java.net.InetSocketAddress
import java.time.Duration
import java.util.UUID

private const val FOOD = "0195d3a0-0000-7000-8000-000000000001"
private const val DAY = "/v1/diary/2026-12-01"

/** The whole service on real PostgreSQL and Kafka, with a web server in the place of the food catalog. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class NutritionServiceTest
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
            body: String? = null,
            person: String = ana,
            claims: Map<String, Any> = mapOf("tz" to "Europe/Madrid"),
        ): MockHttpServletResponse =
            mvc
                .perform(
                    request(HttpMethod.valueOf(method), path)
                        .header("Authorization", "Bearer ${issuer.token(tenant, person, claims)}")
                        .header("Idempotency-Key", "${UUID.randomUUID()}")
                        .apply { body?.let { contentType(MediaType.APPLICATION_JSON).content(it) } },
                ).andReturn()
                .response

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        /** What the identity service publishes when somebody answers. */
        private fun answer(
            type: String,
            schema: String,
            at: Long,
            person: String = ana,
        ) {
            val codec = AvroEventCodec.load("events/$schema/v1")
            val event =
                GenericRecordBuilder(codec.schema)
                    .set("personId", person)
                    .set("purpose", "HEALTH_DATA")
                    .set("version", 1)
                    .set("occurredAt", at)
                    .build()
            val record = ProducerRecord("vivara.identity.user.v1", person, codec.encode(event))
            mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to "${TenantId.PLATFORM}", "type" to type)
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            producer.send(record).get()
        }

        private fun awaitCanLog(
            expected: Boolean,
            person: String = ana,
        ) = await.atMost(Duration.ofSeconds(20)).untilAsserted {
            call("GET", DAY, person = person).json()["canLog"].asBoolean() shouldBe expected
        }

        @Test
        fun `after the consent people log what they eat, without it they can only take it back`() {
            val lunch = """{"meal":"LUNCH","food":{"id":"$FOOD","amount":200}}"""
            call("POST", "$DAY/entries", lunch).contentAsString shouldContain "nutrition.consent-needed"

            answer("ConsentGranted", "consent-granted", 1_000)
            awaitCanLog(true)
            val id = call("POST", "$DAY/entries", lunch).json()["id"].asString()
            call("POST", "$DAY/entries", """{"meal":"DINNER","quick":{"energyKcal":800}}""").status shouldBe 201
            call("PUT", "/v1/entries/$id", """{"meal":"LUNCH","amount":100}""").status shouldBe 204
            call("POST", "/v1/diary/2026-12-02/copies", """{"from":"2026-12-01"}""").json()["entries"].asInt() shouldBe
                2

            listOf(DAY, "/v1/diary/2026-12-02").forEach {
                call("GET", it).json()["totals"]["energyKcal"].asString() shouldBe "861.5"
            }
            // Somebody who travels finds everything on the day where it was.
            call("GET", DAY, claims = mapOf("tz" to "Pacific/Auckland")).json()["entries"].size() shouldBe 2
            call("GET", DAY, person = "${UUID.randomUUID()}").json()["entries"].size() shouldBe 0

            val goal = """{"energyKcal":2000,"proteinG":100,"carbohydrateG":250,"fatG":67}"""
            call("PUT", "/v1/targets/2026-12-02", goal).status shouldBe 204
            val milk = """{"name":"Hot milk","portions":2,"ingredients":[{"id":"$FOOD","amount":400}]}"""
            val recipe = call("POST", "/v1/recipes", milk).json()["id"].asString()
            val portion = """{"meal":"SNACK","recipe":{"id":"$recipe","portions":1}}"""
            call("POST", "/v1/diary/2026-12-02/entries", portion).status shouldBe 201
            call("DELETE", "/v1/recipes/$recipe").status shouldBe 204
            call("GET", "/v1/diary/2026-12-02").json().let {
                it["totals"]["energyKcal"].asString() shouldBe "984.5"
                it["target"]["goal"]["energyKcal"].asInt() shouldBe 2000
            }
            call("GET", DAY).json()["target"].isNull shouldBe true

            answer("ConsentWithdrawn", "consent-withdrawn", 2_000)
            awaitCanLog(false)
            call("POST", "$DAY/entries", lunch).status shouldBe 403
            call("DELETE", "/v1/entries/$id").status shouldBe 204
            call("GET", DAY).json()["entries"].size() shouldBe 1
        }

        @Test
        fun `a colleague logs a shared recipe, not a private one`() {
            val (coach, bea) = List(2) { "${UUID.randomUUID()}" }
            answer("ConsentGranted", "consent-granted", 1_000, bea)
            awaitCanLog(true, bea)

            fun add(shared: Boolean) =
                call(
                    "POST",
                    "/v1/recipes",
                    """{"name":"Milk","portions":2,"ingredients":[{"id":"$FOOD","amount":400}],"shared":$shared}""",
                    person = coach,
                    claims = mapOf("perms" to listOf("foods:manage")),
                ).json()["id"].asString()

            fun log(recipe: String) =
                call(
                    "POST",
                    "$DAY/entries",
                    """{"meal":"SNACK","recipe":{"id":"$recipe","portions":1}}""",
                    person = bea,
                )

            val (shared, private) = listOf(true, false).map(::add)
            log(shared).status shouldBe 201
            log(private).contentAsString shouldContain "/recipe/id"
            call("GET", "/v1/recipes/$private", person = bea).status shouldBe 404
            call("DELETE", "/v1/recipes/$shared", person = bea).status shouldBe 403
            call("GET", DAY, person = bea).json()["totals"]["energyKcal"].asInt() shouldBe 123
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/nutrition/v1.yaml").readText()
            val paths = Yaml().load<Map<String, Map<String, Map<String, Any>>>>(document).getValue("paths")
            val documented = paths.flatMap { (path, methods) -> methods.keys.map { "${it.uppercase()} $path" } }
            val offered =
                mappings.handlerMethods
                    .filterValues { it.beanType.packageName.startsWith("io.github.adrianrevilla009.vivara.nutrition") }
                    .keys
                    .flatMap { info ->
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it" } }
                    }

            offered shouldContainExactlyInAnyOrder documented
        }

        companion object {
            private val issuer = TestTokenIssuer()
            private val producer by lazy {
                KafkaProducer(
                    mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers),
                    StringSerializer(),
                    ByteArraySerializer(),
                )
            }
            private val catalog =
                HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
                    createContext("/v1/foods/$FOOD") { exchange ->
                        val facts = """"brand":null,"basis":"ML","nutrition":{"energyKcal":61.5},"servings":[]"""
                        val food = """{"name":"Milk",$facts}""".toByteArray()
                        exchange.responseHeaders.add("Content-Type", "application/json")
                        exchange.sendResponseHeaders(200, food.size.toLong())
                        exchange.responseBody.use { it.write(food) }
                    }
                    start()
                }

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }
                registry.add("FOOD_CATALOG_URL") { "http://127.0.0.1:${catalog.address.port}" }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                producer.close()
                issuer.close()
                catalog.stop(0)
            }
        }
    }
