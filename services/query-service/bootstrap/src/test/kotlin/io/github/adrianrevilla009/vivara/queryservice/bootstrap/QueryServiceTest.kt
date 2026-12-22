package io.github.adrianrevilla009.vivara.queryservice.bootstrap

import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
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
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.yaml.snakeyaml.Yaml
import java.io.File
import java.time.Duration
import java.util.UUID

/** The whole service on real PostgreSQL and Kafka. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class QueryServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private val tenant = "${UUID.randomUUID()}"
        private val ana = "${UUID.randomUUID()}"

        private fun publish(
            topic: String,
            type: String,
            schema: String,
            fields: Map<String, Any>,
        ) {
            val codec = AvroEventCodec.load("events/$schema/v1")
            val event = GenericRecordBuilder(codec.schema).set("personId", ana).set("occurredAt", 1L)
            fields.forEach { (name, value) -> event.set(name, value) }
            val record = ProducerRecord(topic, ana, codec.encode(event.build()))
            mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to tenant, "type" to type)
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            producer.send(record).get()
        }

        private fun publishDay(
            revision: Long,
            energy: String,
            date: String = "2026-12-01",
        ) = publish(
            "vivara.nutrition.diary.v1",
            "DiaryDayChanged",
            "diary-day-changed",
            mapOf(
                "date" to date,
                "revision" to revision,
                "entries" to 1,
                "totals" to mapOf("energyKcal" to energy),
                "incomplete" to emptyList<String>(),
            ),
        )

        private fun overview(person: String = ana) =
            mvc
                .perform(
                    get("/v1/nutrition/days?from=2026-12-01&to=2026-12-07")
                        .header("Authorization", "Bearer ${issuer.token(tenant, person)}"),
                ).andReturn()
                .response.contentAsString

        @Test
        fun `what happens in the diary shows here, for its person only`() {
            publishDay(2, "1800")
            publishDay(1, "900")
            // In the same partition: once it shows, the older one before it was handled.
            publishDay(1, "1200", "2026-12-02")
            publish(
                "vivara.nutrition.target.v1",
                "TargetChanged",
                "target-changed",
                mapOf("validFrom" to "2026-11-01", "revision" to 1L, "nutrients" to mapOf("energyKcal" to "2000")),
            )

            fun day(
                date: String,
                energy: Int,
            ) = """{"date":"$date","entries":1,"totals":{"energyKcal":$energy},"incomplete":[],""" +
                """"goal":{"energyKcal":2000}}"""
            val days = "${day("2026-12-01", 1800)},${day("2026-12-02", 1200)}"
            await.atMost(Duration.ofSeconds(20)).untilAsserted {
                overview() shouldBe """{"days":[$days],"average":{"energyKcal":1500.000},"incomplete":[]}"""
            }
            overview("${UUID.randomUUID()}") shouldBe """{"days":[],"average":{},"incomplete":[]}"""
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/query-service/v1.yaml").readText()
            val paths = Yaml().load<Map<String, Map<String, Map<String, Any>>>>(document).getValue("paths")
            val documented = paths.flatMap { (path, methods) -> methods.keys.map { "${it.uppercase()} $path" } }
            val offered =
                mappings.handlerMethods
                    .filterValues {
                        it.beanType.packageName.startsWith(
                            "io.github.adrianrevilla009.vivara.queryservice",
                        )
                    }.keys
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

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                producer.close()
                issuer.close()
            }
        }
    }
