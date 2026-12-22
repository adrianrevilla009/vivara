package io.github.adrianrevilla009.vivara.dataloader.bootstrap

import com.sun.net.httpserver.HttpServer
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.OutboxRelay
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.apache.avro.generic.GenericRecord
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
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.kafka.annotation.KafkaListener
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPOutputStream

/** The whole service on real PostgreSQL and Kafka; [OutboxRelay] is Debezium, a web server is Open Food Facts. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class DataLoaderServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val catalog: Catalog,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        /** Listens where the food catalog does. */
        class Catalog {
            val names = CopyOnWriteArrayList<String>()
            private val codec = AvroEventCodec.load("events/foods-loaded/v1")

            @KafkaListener(topics = ["vivara.data-loader.foods.v1"], groupId = "test-catalog")
            fun on(payload: ByteArray) {
                (codec.decode(payload)["foods"] as List<*>).forEach { names += "${(it as GenericRecord)["name"]}" }
            }
        }

        @TestConfiguration
        class Listening {
            @Bean
            fun catalog() = Catalog()
        }

        private fun call(
            method: String,
            path: String,
            body: String? = null,
            token: String = root.token(null, "${UUID.randomUUID()}"),
        ): MockHttpServletResponse =
            mvc
                .perform(
                    request(HttpMethod.valueOf(method), path)
                        .header("Authorization", "Bearer $token")
                        .header("Idempotency-Key", "${UUID.randomUUID()}")
                        .apply { body?.let { contentType(MediaType.APPLICATION_JSON).content(it) } },
                ).andReturn()
                .response

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        /** Loads the source and gives what became of it. */
        private fun load(): JsonNode {
            val id = call("POST", LOADS, """{"source":"OPEN_FOOD_FACTS"}""").json()["id"].asString()
            var run: JsonNode? = null
            await.atMost(PATIENCE).untilAsserted {
                run = call("GET", LOADS).json()["items"].values().single { it["id"].asString() == id }
                run!!["finishedAt"].isNull shouldBe false
            }
            return run!!
        }

        private fun catalogHas(vararg names: String) =
            await.atMost(PATIENCE).untilAsserted {
                relay.forward()
                catalog.names shouldContainExactlyInAnyOrder names.toList()
            }

        private fun JsonNode.counts() = listOf("state", "read", "rejected", "sent").map { this[it].asString() }

        @Test
        fun `a source is loaded, only changes follow, and the bad records can be seen`() {
            file = listOf("1\tMilk\t63", "2\tBread\t250", "3\tWonder\t5000")
            val first = load()

            first.counts() shouldBe listOf("COMPLETED", "3", "1", "2")
            catalogHas("Milk", "Bread")
            call("GET", "$LOADS/${first["id"].asString()}/rejected").json()["items"].toString() shouldBe
                """[{"position":3,"sourceId":"3","defect":"IMPOSSIBLE_AMOUNT"}]"""

            file = listOf("1\tMilk\t63", "2\tWhole bread\t250")
            load().counts() shouldBe listOf("COMPLETED", "2", "0", "1")
            catalogHas("Milk", "Bread", "Whole bread")

            file = null
            load()["state"].asString() shouldBe "FAILED"
        }

        @Test
        fun `only operators get in`() {
            val member = issuer.token("${UUID.randomUUID()}", "${UUID.randomUUID()}")

            call("GET", LOADS, token = member).status shouldBe 401
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/data-loader/v1.yaml").readText()
            val paths = Yaml().load<Map<String, Map<String, Map<String, Any>>>>(document).getValue("paths")
            val documented =
                paths.flatMap { (path, methods) -> methods.keys.map { "${it.uppercase()} $path" } }
            val offered =
                mappings.handlerMethods
                    .filterValues { it.beanType.packageName.startsWith("io.github.adrianrevilla009.vivara.dataloader") }
                    .keys
                    .flatMap { info ->
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it" } }
                    }

            offered shouldContainExactlyInAnyOrder documented
        }

        companion object {
            private const val LOADS = "/v1/root/loads"
            private val PATIENCE = Duration.ofSeconds(20)
            private val issuer = TestTokenIssuer()
            private val root = TestTokenIssuer("https://auth.test/realms/root")
            private val relay = OutboxRelay()

            /** Code, name and energy of each product; null when the site is down. */
            @Volatile
            private var file: List<String>? = null

            private val site =
                HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
                    createContext("/foods.csv.gz") { exchange ->
                        val lines = file
                        exchange.sendResponseHeaders(if (lines == null) 503 else 200, 0)
                        GZIPOutputStream(exchange.responseBody).use { out ->
                            out.write("$COLUMNS\n${lines.orEmpty().joinToString("\n") { it.toLine() }}\n".toByteArray())
                        }
                    }
                    start()
                }
            private const val COLUMNS =
                "code\tproduct_name\tenergy-kcal_100g\tlast_modified_t\tgeneric_name\tbrands\tcountries_tags" +
                    "\tserving_size\tserving_quantity"

            private fun String.toLine() = "$this\t1700000000\t\t\ten:spain\t\t"

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register, root::registerRoot)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }
                registry.add("vivara.feeds.open-food-facts[0]") {
                    "http://127.0.0.1:${site.address.port}/foods.csv.gz"
                }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                relay.close()
                issuer.close()
                root.close()
                site.stop(0)
            }
        }
    }
