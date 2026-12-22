package io.github.adrianrevilla009.vivara.audit.bootstrap

import io.github.adrianrevilla009.vivara.audit.adapters.inbound.AuditRecordedListener
import io.github.adrianrevilla009.vivara.platform.audit.AuditMessage
import io.github.adrianrevilla009.vivara.platform.audit.AuditRecord
import io.github.adrianrevilla009.vivara.platform.audit.AuditTrail
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.producer.KafkaProducer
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
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.yaml.snakeyaml.Yaml
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.time.Duration

/** The whole service on real PostgreSQL and Kafka, fed the way every service reports. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class AuditServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private val tenant = TenantId.new()
        private val user = ActorId.new()

        private fun call(
            path: String,
            token: String?,
        ): MockHttpServletResponse =
            mvc
                .perform(get(path).apply { token?.let { header("Authorization", "Bearer $it") } })
                .andReturn()
                .response

        private fun auditor(tenant: TenantId = this.tenant) =
            issuer.token("$tenant", "$user", mapOf("perms" to listOf("audit:read")))

        private fun entries(
            token: String = auditor(),
            path: String = "/v1/entries",
        ): List<JsonNode> = JsonMapper().readTree(call(path, token).contentAsString)["items"].values().toList()

        private fun actions(tenant: TenantId = this.tenant) = entries(auditor(tenant)).map { it["action"].asString() }

        /** Reports [action] and sends the event [times] times. */
        private fun report(
            action: String,
            times: Int = 1,
        ) {
            val messages = mutableListOf<AuditMessage>()
            AuditTrail(TimeSource.system(), messages::add)
                .record(AuditRecord(tenant, Actor.User(user), action, "member", "m-1", mapOf("role" to "coach")))
            repeat(times) { messages.forEach { send(it.payload, it) } }
        }

        private fun send(
            payload: ByteArray,
            message: AuditMessage,
        ) {
            val record = ProducerRecord(AuditRecordedListener.TOPIC, message.key, payload)
            mapOf("id" to message.id, "tenant_id" to message.tenantId, "type" to message.type)
                .forEach { (name, value) -> record.headers().add(name, "$value".toByteArray()) }
            producer.send(record).get()
        }

        @Test
        fun `what a service reports is stored once and only its tenant reads it`() {
            report("member.invited", times = 2)
            report("member.removed")

            await.atMost(Duration.ofSeconds(30)).untilAsserted {
                actions() shouldContainExactly listOf("member.removed", "member.invited")
            }
            val entry = entries().first()
            entry["actor"].toString() shouldBe """{"type":"USER","id":"$user"}"""
            entry["target"].toString() shouldBe """{"type":"member","id":"m-1"}"""
            entry["details"].toString() shouldBe """{"role":"coach"}"""
            actions(TenantId.new()) shouldBe emptyList()
        }

        @Test
        fun `an entry that cannot be read does not stop the others`() {
            val broken = mutableListOf<AuditMessage>()
            AuditTrail(TimeSource.system(), broken::add).record(AuditRecord(tenant, Actor.System, " ", "a", "m-1"))
            send(broken.single().payload, broken.single())
            send("not an event".toByteArray(), broken.single())
            report("after")

            await.atMost(Duration.ofSeconds(30)).untilAsserted { actions() shouldContainExactly listOf("after") }
        }

        @Test
        fun `an operator reads any trail and leaves a mark in it`() {
            val operator = root.token(null, "$user")

            entries(operator, "/v1/root/entries?tenant=$tenant") shouldBe emptyList()
            call("/v1/root/entries", operator).status shouldBe 200

            entries().single()["actor"].toString() shouldBe """{"type":"OPERATOR","id":"$user"}"""
        }

        @Test
        fun `the next page starts where the last one ended`() {
            val operator = root.token(null, "$user")
            repeat(3) { call("/v1/root/entries?tenant=$tenant", operator) }

            val first = JsonMapper().readTree(call("/v1/entries?limit=2", auditor()).contentAsString)
            val rest = entries(path = "/v1/entries?limit=2&cursor=${first["next"].asString()}")

            rest.size shouldBe 1
            rest.single()["id"].asString() shouldBe entries().last()["id"].asString()
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/audit/v1.yaml").readText()
            val documented =
                Yaml()
                    .load<Map<String, Map<String, Map<String, Any>>>>(document)
                    .getValue("paths")
                    .flatMap { (path, operations) -> operations.keys.map { "${it.uppercase()} $path" } }
            val offered =
                mappings.handlerMethods
                    .filterValues { it.beanType.packageName.startsWith("io.github.adrianrevilla009.vivara.audit") }
                    .keys
                    .flatMap { info ->
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it" } }
                    }

            offered.sorted() shouldBe documented.sorted()
        }

        companion object {
            private val issuer = TestTokenIssuer()
            private val root = TestTokenIssuer("https://auth.test/realms/root")
            private val producer by lazy {
                val broker = mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers)
                KafkaProducer(broker, StringSerializer(), ByteArraySerializer())
            }

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register, root::registerRoot)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                producer.close()
                issuer.close()
                root.close()
            }
        }
    }
