package io.github.adrianrevilla009.vivara.training.bootstrap

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.github.adrianrevilla009.vivara.training.application.ImportHealth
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
import java.time.Duration
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** The whole service on real PostgreSQL and Kafka. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class TrainingServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
        private val imports: ImportHealth,
    ) {
        private val tenant = "${UUID.randomUUID()}"
        private val eva = "${UUID.randomUUID()}"
        private val leo = "${UUID.randomUUID()}"

        private fun call(
            method: String,
            path: String,
            body: String? = null,
            person: String = leo,
            type: MediaType = MediaType.APPLICATION_JSON,
        ): MockHttpServletResponse {
            val perms = if (person == eva) listOf("training:manage") else emptyList()
            val call =
                request(HttpMethod.valueOf(method), path)
                    .header("Authorization", "Bearer ${issuer.token(tenant, person, mapOf("perms" to perms))}")
                    .header("Idempotency-Key", "${UUID.randomUUID()}")
            body?.let { call.contentType(type).content(it) }
            return mvc.perform(call).andReturn().response
        }

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        private fun items(
            path: String,
            person: String = leo,
        ) = call("GET", path, person = person)
            .json()["items"]
            .values()
            .toList()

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

        private fun agree(person: String) {
            val consent =
                mapOf("personId" to person, "purpose" to "HEALTH_DATA", "version" to 1, "occurredAt" to 1_000L)
            send("vivara.identity.user.v1", "ConsentGranted", "consent-granted", "${TenantId.PLATFORM}", consent)
            eventually { call("PUT", WEIGHT, """{"value":80}""", person).status shouldBe 204 }
        }

        @Test
        fun `from a program over a workout to a record`() {
            val squat = items("/v1/exercises").first { it["names"]["en"].asString() == "Back squat" }["id"].asString()
            val session =
                """{"week":1,"day":1,"title":"Strength","note":"","work":[{"exerciseId":"$squat","sets":5,"reps":5}]}"""
            val program =
                call(
                    "POST",
                    "/v1/programs",
                    """{"title":"Base","sessions":[$session]}""",
                    eva,
                ).json()["id"].asString()
            val given = """{"personId":"$leo","name":"Leo","startsOn":"2026-01-12"}"""
            val assignment = call("POST", "/v1/programs/$program/assignments", given, eva).json()["id"].asString()

            fun workout(grams: Int) =
                """{"on":"2026-01-12","title":"Strength","sets":[{"exerciseId":"$squat","reps":5,"grams":$grams}],""" +
                    """"assignmentId":"$assignment","session":0}"""
            call("POST", "/v1/workouts", workout(80_000)).contentAsString shouldContain "training.consent-needed"
            agree(leo)
            // One, three and five repetitions.
            call("POST", "/v1/workouts", workout(80_000)).json()["records"].size() shouldBe 3
            call("POST", "/v1/workouts", workout(70_000)).json()["records"].size() shouldBe 0

            items("/v1/me/programs").single()["sessions"][0]["done"].asBoolean() shouldBe true
            items("/v1/assignments", eva).single()["done"].asInt() shouldBe 1
            items("/v1/records").map { it["value"].asInt() }.distinct() shouldBe listOf(80_000)
            items("/v1/workouts?from=2026-01-01&to=2026-02-01", eva).size shouldBe 0
        }

        @Test
        fun `a leaderboard shows whoever wants it, until they leave`() {
            agree(leo)
            val wod =
                call(
                    "POST",
                    "/v1/wods",
                    """{"on":"2026-01-12","title":"Monday","text":"21-15-9","scoring":"TIME"}""",
                    eva,
                ).json()["id"].asString()
            call("PUT", "/v1/wods/$wod/result", """{"value":245}""").status shouldBe 204
            items("/v1/wods/$wod/leaderboard", eva).size shouldBe 0
            call("PUT", "/v1/me/leaderboards", """{"shown":true,"name":"Lion"}""").status shouldBe 204
            items("/v1/wods/$wod/leaderboard", eva).single()["name"].asString() shouldBe "Lion"

            val gone =
                mapOf(
                    "memberId" to "${UUID.randomUUID()}",
                    "personId" to leo,
                    "change" to "REMOVED",
                    "role" to "CLIENT",
                    "occurredAt" to System.currentTimeMillis(),
                )
            send("vivara.tenant.membership.v1", "MembershipChanged", "membership-changed", tenant, gone)
            eventually { items("/v1/wods/$wod/leaderboard", eva).size shouldBe 0 }
        }

        @Test
        fun `the same file twice adds nothing twice`() {
            agree(leo)
            val file =
                """
                <gpx><trk><name>Run</name><trkseg>
                <trkpt lat="40.41" lon="-3.7"><time>2026-01-12T07:00:00Z</time></trkpt>
                <trkpt lat="40.42" lon="-3.7"><time>2026-01-12T07:06:00Z</time></trkpt>
                </trkseg></trk></gpx>
                """

            fun import(content: String) = call("POST", IMPORTS, content, type = MediaType.APPLICATION_OCTET_STREAM)
            import(file).contentAsString shouldBe """{"format":"GPX","workouts":1,"figures":0,"known":0}"""
            import(file).contentAsString shouldBe """{"format":"GPX","workouts":0,"figures":0,"known":1}"""
            items("/v1/workouts?from=2026-01-01&to=2026-02-01").single()["metres"].asInt() shouldBe 1_112
            import("a photo").contentAsString shouldContain "training.unreadable-file"
        }

        @Test
        fun `the same file twice at the same time adds nothing twice`() {
            agree(leo)
            val points =
                (0..9).joinToString(
                    "",
                ) { """<trkpt lat="40.4$it" lon="-3"><time>2026-01-12T07:0$it:00Z</time></trkpt>""" }
            val file = "<gpx><trk><trkseg>$points</trkseg></trk></gpx>".toByteArray()
            val context = RequestContext(TenantId.parse(tenant), Actor.User(ActorId.parse(leo)), emptySet())
            val workouts =
                Executors.newFixedThreadPool(2).use { pool ->
                    val start = CountDownLatch(1)
                    val done =
                        List(2) {
                            pool.submit<Int?> {
                                start.await()
                                imports.import(context, file.inputStream(), ZoneOffset.UTC).getOrNull()?.workouts
                            }
                        }
                    start.countDown()
                    done.map { it.get() }
                }
            workouts shouldContainExactlyInAnyOrder listOf(0, 1)
            items("/v1/workouts?from=2026-01-01&to=2026-02-01").size shouldBe 1
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/training/v1.yaml").readText()
            val paths = Yaml().load<Map<String, Map<String, Map<String, Any>>>>(document).getValue("paths")
            val documented =
                paths.flatMap { (path, methods) ->
                    (methods.keys - "parameters").map { "${it.uppercase()} $path" }
                }
            val offered =
                mappings.handlerMethods
                    .filterValues {
                        it.beanType.packageName.startsWith("io.github.adrianrevilla009.vivara.training")
                    }.keys
                    .flatMap { info ->
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it" } }
                    }

            offered shouldContainExactlyInAnyOrder documented
        }

        companion object {
            private const val WEIGHT = "/v1/figures/WEIGHT/2026-01-12"
            private const val IMPORTS = "/v1/imports?timeZone=Europe/Madrid"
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
