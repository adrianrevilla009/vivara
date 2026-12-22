package io.github.adrianrevilla009.vivara.platform.messaging

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.producer.ProducerRecord
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.CannotCreateTransactionException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@SpringBootTest(
    classes = [EventDeliveryTest.App::class],
    properties = ["vivara.messaging.max-retries=2", "vivara.messaging.first-retry-after=10ms"],
)
class EventDeliveryTest
    @Autowired
    constructor(
        private val template: KafkaTemplate<String, String>,
        private val app: App,
    ) {
        @EnableAutoConfiguration
        class App {
            val attempts = CopyOnWriteArrayList<String>()
            val handled = LinkedBlockingQueue<EventEnvelope>()
            val dead = LinkedBlockingQueue<ConsumerRecord<String, ByteArray>>()

            @KafkaListener(topics = ["orders"], groupId = "app")
            fun onOrder(record: ConsumerRecord<String, ByteArray?>) {
                val event = record.toEnvelope()
                attempts += event.payload.decodeToString()
                check(event.payload.decodeToString() != "poison")
                if (event.payload.decodeToString() == "outage" && attempts.count { it == "outage" } <= OUTAGE) {
                    throw IllegalStateException(CannotCreateTransactionException("database down"))
                }
                handled += event
            }

            @KafkaListener(topics = ["orders-dlt"], groupId = "dead")
            fun onDead(record: ConsumerRecord<String, ByteArray>) {
                dead += record
            }
        }

        private val tenant = TenantId.new()

        private fun send(
            payload: String,
            headers: Map<String, String> = headers(),
        ) {
            val record = ProducerRecord("orders", "same-key", payload)
            headers.forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            template.send(record).get(20, TimeUnit.SECONDS)
        }

        private fun headers() =
            mapOf("id" to UuidV7.generate().toString(), "tenant_id" to "$tenant", "type" to "OrderPlaced")

        @Test
        fun `a poison message is retried, moved aside and does not block the next one`() {
            send("poison")
            send("malformed", headers = mapOf("id" to "nonsense"))
            send("good")

            val good = app.handled.poll(30, TimeUnit.SECONDS)
            good?.payload?.decodeToString() shouldBe "good"
            good?.tenantId shouldBe tenant
            good?.type shouldBe "OrderPlaced"
            app.attempts.count { it == "poison" } shouldBe 3
            val dead = List(2) { app.dead.poll(20, TimeUnit.SECONDS) }
            dead.map { it?.value()?.decodeToString() } shouldBe listOf("poison", "malformed")
            val headers = dead.filterNotNull().flatMap { it.headers() }.map { it.key() }
            headers shouldContain "kafka_dlt-exception-fqcn"
            headers shouldNotContain "kafka_dlt-exception-message"
            headers shouldNotContain "kafka_dlt-exception-stacktrace"
        }

        @Test
        fun `an outage is waited out, however often it takes`() {
            send("outage")

            val event = generateSequence { app.handled.poll(30, TimeUnit.SECONDS) }.first()
            event.payload.decodeToString() shouldBe "outage"
            app.attempts.count { it == "outage" } shouldBe OUTAGE + 1
        }

        @Test
        fun `an event without a header or payload is malformed`() {
            val record = ConsumerRecord<String, ByteArray?>("orders", 0, 0, "k", null)
            shouldThrow<MalformedEventException> { record.toEnvelope() }
            headers().forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            shouldThrow<MalformedEventException> { record.toEnvelope() }
        }

        companion object {
            private const val OUTAGE = 5 // more than max-retries

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestKafka.register { name, value -> registry.add(name, value) }
        }
    }
