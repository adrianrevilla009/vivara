package io.github.adrianrevilla009.vivara.platform.privacy

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.BadSqlGrammarException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Path
import java.security.Principal
import java.time.Instant
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.listDirectoryEntries

@SpringBootTest(
    classes = [PrivacyTest.App::class],
    properties = [
        "spring.application.name=shop",
        "spring.kafka.producer.value-serializer=org.apache.kafka.common.serialization.ByteArraySerializer",
    ],
)
@AutoConfigureMockMvc(addFilters = false)
class PrivacyTest
    @Autowired
    constructor(
        private val http: MockMvc,
        private val jdbc: JdbcTemplate,
        private val kafka: KafkaTemplate<String, ByteArray>,
        private val published: LinkedBlockingQueue<PrivacyMessage>,
    ) {
        @EnableAutoConfiguration
        class App {
            @Bean
            fun published() = LinkedBlockingQueue<PrivacyMessage>()

            @Bean
            fun personalData(
                jdbc: JdbcTemplate,
                transactions: TransactionTemplate,
                published: LinkedBlockingQueue<PrivacyMessage>,
            ): ErasableData =
                PersonalTables(
                    PersonalQueries(
                        jdbc,
                        { _, work -> transactions.executeWithoutResult { work() } },
                        mapOf(
                            "orders" to "SELECT to_jsonb(o) FROM purchase o WHERE person_id = :person ORDER BY item",
                            "reviews" to "SELECT to_jsonb(r) FROM review r WHERE person_id = :person",
                        ),
                    ),
                    published::add,
                    listOf(
                        "DELETE FROM review WHERE person_id = :person",
                        "DELETE FROM purchase WHERE person_id = :person",
                    ),
                )
        }

        private val ana = ActorId.new()
        private val ben = ActorId.new()

        @BeforeEach
        fun rows() {
            jdbc.execute(
                "DROP TABLE IF EXISTS purchase, review; " +
                    "CREATE TABLE purchase (person_id uuid, item text); " +
                    "CREATE TABLE review (person_id uuid, stars int)",
            )
            listOf(ana to "apples", ana to "pears", ben to "bread").forEach { (person, item) ->
                jdbc.update("INSERT INTO purchase VALUES (?, ?)", person.value, item)
            }
        }

        private fun export(person: ActorId) =
            http
                .get(
                    "/v1/me/data",
                ) { principal = Principal { "$person" } }
                .andExpect { status { isOk() } }

        @Test
        fun `the export has the rows of the person who asks, and an empty section is left out`() {
            export(ana).andExpect {
                content {
                    json(
                        """
                        {"service": "shop", "sections": {"orders": [
                          {"person_id": "$ana", "item": "apples"}, {"person_id": "$ana", "item": "pears"}]}}
                        """,
                        JsonCompareMode.STRICT,
                    )
                }
            }
            jdbc.update("INSERT INTO review VALUES (?, 5)", ben.value)
            export(ben).andExpect {
                jsonPath("$.sections.orders[0].item") { value("bread") }
                jsonPath("$.sections.reviews[0].stars") { value(5) }
            }
            export(ActorId.new()).andExpect { content { json("""{"service": "shop", "sections": {}}""") } }
        }

        @Test
        fun `a failed export leaves no file behind`() {
            fun files() = Path.of(System.getProperty("java.io.tmpdir")).listDirectoryEntries("export*.json").size
            val before = files()
            jdbc.execute("DROP TABLE review")

            val failure = shouldThrow<Exception> { http.get("/v1/me/data") { principal = Principal { "$ana" } } }
            failure.cause.shouldBeInstanceOf<BadSqlGrammarException>()
            files() shouldBe before
        }

        @Test
        fun `a request erases the person, nobody else, and is answered every time`() {
            val request = ErasureRequest(UUID.randomUUID(), ana, 1)

            repeat(2) {
                kafka.send(
                    ErasureListener.TOPIC,
                    PrivacyMessages.request(UUID.randomUUID(), request, Instant.now()).payload,
                )
                val answer = checkNotNull(published.poll(30, TimeUnit.SECONDS))

                PrivacyMessages.readAnswer(answer.payload) shouldBe ErasureAnswer(request.erasure, ana, "shop", 1)
                answer.type shouldBe "PersonErased"
                answer.key shouldBe "$ana"
            }
            jdbc.queryForList("SELECT item FROM purchase", String::class.java) shouldContainExactly listOf("bread")
        }

        @Test
        fun `whoever is erased leaves every tenant first`() {
            jdbc.execute("ALTER TABLE purchase ADD tenant_id uuid DEFAULT gen_random_uuid()")
            val left = mutableListOf<String>()
            val farewell =
                Farewell("SELECT DISTINCT tenant_id FROM purchase WHERE person_id = :person") { tenant, person ->
                    val rows = "SELECT count(*) FROM purchase WHERE tenant_id = ? AND person_id = ?"
                    left += "$person ${jdbc.queryForObject(rows, Int::class.java, tenant.value, person.value)}"
                }
            val queries = PersonalQueries(jdbc, { _, work -> work() }, emptyMap())
            val delete = listOf("DELETE FROM purchase WHERE person_id = :person")
            val data = PersonalTables(queries, published::add, delete, farewell)

            repeat(2) {
                val answer = ErasureAnswer(UUID.randomUUID(), ana, "shop", 1)
                data.erase(ana, PrivacyMessages.answer(UUID.randomUUID(), answer, Instant.now()))
            }
            left shouldContainExactly listOf("$ana 1", "$ana 1")
            published.size shouldBe 2
            published.clear()
        }

        @Test
        fun `a message says where it goes and what it is about`() {
            val now = Instant.now()
            val request = ErasureRequest(UUID.randomUUID(), ana, 2)
            val asked = PrivacyMessages.request(UUID.randomUUID(), request, now)
            asked.stream shouldBe "privacy.erasure.v1"
            asked.type shouldBe "ErasureRequested"
            PrivacyMessages.readRequest(asked.payload) shouldBe request

            val answered =
                PrivacyMessages.answer(UUID.randomUUID(), ErasureAnswer(request.erasure, ana, "shop", 2), now)
            answered.stream shouldBe "privacy.answer.v1"
            PrivacyMessages.readAnswer(answered.payload).run { service to round } shouldBe ("shop" to 2)
        }

        @Test
        fun `a message that is no request is refused`() {
            shouldThrow<UnreadablePrivacyMessage> { PrivacyMessages.readRequest(null) }
            shouldThrow<UnreadablePrivacyMessage> { PrivacyMessages.readRequest("nonsense".toByteArray()) }
            val answer =
                PrivacyMessages.answer(
                    UUID.randomUUID(),
                    ErasureAnswer(UUID.randomUUID(), ana, "shop", 1),
                    Instant.now(),
                )
            shouldThrow<UnreadablePrivacyMessage> { PrivacyMessages.readRequest(answer.payload) }
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                TestKafka.register { name, value -> registry.add(name, value) }
                TestPostgres.register { name, value -> registry.add(name, value) }
            }
        }
    }
