package io.github.adrianrevilla009.vivara.chat.bootstrap

import com.mongodb.MongoException
import com.mongodb.MongoSocketException
import com.mongodb.MongoTimeoutException
import com.mongodb.ServerAddress
import com.mongodb.client.MongoDatabase
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestMongo
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringSerializer
import org.awaitility.kotlin.await
import org.awaitility.kotlin.untilAsserted
import org.bson.Document
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.yaml.snakeyaml.Yaml
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Date
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The whole service on real MongoDB and Kafka, asked over real connections. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
)
class ChatServiceTest
    @Autowired
    constructor(
        @param:LocalServerPort private val port: Int,
        private val database: MongoDatabase,
        @param:Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private val tenant = "${UUID.randomUUID()}"
        private val eva = "${UUID.randomUUID()}"
        private val leo = "${UUID.randomUUID()}"
        private val http = HttpClient.newHttpClient()

        private fun request(
            method: String,
            path: String,
            person: String,
            body: String?,
            key: String,
        ): HttpRequest {
            val perms = if (person == eva) listOf("members:read") else emptyList()
            val token =
                issuer.token(
                    tenant,
                    person,
                    mapOf(
                        "perms" to perms,
                        "name" to if (person == eva) "Eva" else "Leo",
                    ),
                )
            return HttpRequest
                .newBuilder(URI("http://localhost:$port$path"))
                .header("Authorization", "Bearer $token")
                .header("Idempotency-Key", key)
                .header("Content-Type", "application/json")
                .method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody())
                .build()
        }

        private fun call(
            method: String,
            path: String,
            person: String,
            body: String? = null,
            key: String = "${UUID.randomUUID()}",
        ): HttpResponse<String> =
            http.send(request(method, path, person, body, key), HttpResponse.BodyHandlers.ofString())

        private fun HttpResponse<String>.json(): JsonNode = JsonMapper().readTree(body())

        /** What the stream of a person says, line by line. */
        private fun listen(person: String): LinkedBlockingQueue<String> {
            val lines = LinkedBlockingQueue<String>()
            val open = request("GET", "/v1/stream", person, null, "stream-key")
            val answer = http.send(open, HttpResponse.BodyHandlers.ofLines())
            answer.statusCode() shouldBe 200
            Thread.ofVirtual().uncaughtExceptionHandler { _, _ -> }.start { answer.body().forEach(lines::add) }
            return lines
        }

        private fun LinkedBlockingQueue<String>.until(line: String) {
            generateSequence { poll(10, TimeUnit.SECONDS) }.find { it == line }.shouldNotBeNull()
        }

        @Test
        fun `a client writes to a coach, who hears of it, reads it and leaves`() {
            call("PUT", "/v1/me/profile", eva).statusCode() shouldBe 204
            call("GET", "/v1/people", leo).json()["items"][0]["name"].asString() shouldBe "Eva"
            val id = call("PUT", "/v1/people/$eva/conversation", leo, "{}").json()["id"].asString()

            val stream = listen(eva)
            stream.until("event: ready")
            val first = call("POST", "/v1/conversations/$id/messages", leo, """{"text":"Hi"}""", "first-key")
            first.statusCode() shouldBe 201
            stream.until("data: {\"conversationId\":\"$id\"}")
            call("POST", "/v1/conversations/$id/messages", leo, """{"text":"Hi"}""", "first-key").body() shouldBe
                first.body()

            val seen = call("GET", "/v1/conversations/$id/messages?after=0", eva).json()["items"]
            seen.values().map { it["text"].asString() } shouldContainExactly listOf("Hi")
            call("GET", "/v1/conversations", eva).json()["items"][0]["unread"].asInt() shouldBe 1
            call("PUT", "/v1/conversations/$id/read", eva, """{"number":1}""").statusCode() shouldBe 204
            call("GET", "/v1/conversations/$id", eva).json()["unread"].asInt() shouldBe 0

            leaves(eva)
            await.atMost(Duration.ofSeconds(30)).untilAsserted {
                call("GET", "/v1/conversations/$id", eva).statusCode() shouldBe 404
            }
            call("POST", "/v1/conversations/$id/messages", leo, """{"text":"?"}""").statusCode() shouldBe 409
        }

        @Test
        fun `somebody who does not read is told by an event`() {
            val id = call("PUT", "/v1/people/$leo/conversation", eva, """{"name":"Leo"}""").json()["id"].asString()
            database.getCollection("outbox").watch().cursor().use { log ->
                call("POST", "/v1/conversations/$id/messages", eva, """{"text":"Hi"}""").statusCode() shouldBe 201
                // As if a minute had passed.
                val past = Date(0)
                database.getCollection("conversation").updateOne(
                    Document("_id", id).append("members.id", leo),
                    Document("\$set", Document("members.$.waitingSince", past).append("tellAt", past)),
                )

                val event =
                    await
                        .atMost(Duration.ofSeconds(30))
                        .until({ log.tryNext()?.fullDocument }, { it != null })
                        .shouldNotBeNull()
                event.getString("type") shouldBe "MessagesWaiting"
                event.getString("aggregateid") shouldBe id
                event.getString("tenant_id") shouldBe tenant
            }
        }

        private fun leaves(person: String) {
            val codec = AvroEventCodec.load("events/membership-changed/v1")
            val event =
                GenericRecordBuilder(codec.schema)
                    .set("memberId", "${UUID.randomUUID()}")
                    .set("personId", person)
                    .set("change", "REMOVED")
                    .set("role", "COACH")
                    .set("occurredAt", System.currentTimeMillis())
                    .build()
            val record = ProducerRecord("vivara.tenant.membership.v1", "key", codec.encode(event))
            mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to tenant, "type" to "MembershipChanged")
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            producer.send(record).get()
        }

        @Test
        fun `a database that is away is worth another try, and anything else is not`() {
            val translate = UseCases().databaseAway()

            translate.translate(MongoTimeoutException("away"))?.code shouldBe PlatformErrors.UNAVAILABLE
            translate.translate(MongoSocketException("gone", ServerAddress()))?.code shouldBe PlatformErrors.UNAVAILABLE
            val busy = MongoException("busy").apply { addLabel(MongoException.TRANSIENT_TRANSACTION_ERROR_LABEL) }
            translate.translate(busy)?.code shouldBe PlatformErrors.UNAVAILABLE
            translate.translate(MongoException("wrong")) shouldBe null
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/chat/v1.yaml").readText()
            val paths = Yaml().load<Map<String, Map<String, Map<String, Any>>>>(document).getValue("paths")
            val documented =
                paths.flatMap { (path, methods) ->
                    (methods.keys - "parameters").map { "${it.uppercase()} $path" }
                }
            val offered =
                mappings.handlerMethods
                    .filterValues { it.beanType.packageName.startsWith("io.github.adrianrevilla009.vivara.chat") }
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

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                listOf(TestMongo::register, TestKafka::register, issuer::register)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }

            @JvmStatic
            @AfterAll
            fun close() {
                producer.close()
                issuer.close()
            }
        }
    }
