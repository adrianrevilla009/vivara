package io.github.adrianrevilla009.vivara.platform.testing.containers

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.ByteArrayDeserializer
import org.apache.kafka.common.serialization.StringDeserializer
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.sql.SQLException
import java.time.Duration
import java.util.UUID

class TestContainersTest {
    private fun registered(register: (PropertySink) -> Unit) =
        buildMap { register { name, value -> put(name, value().toString()) } }

    @Test
    fun `PostgreSQL migrates from scratch each time and its role is no superuser`() {
        val spring = registered(TestPostgres::register)
        repeat(2) { TestPostgres.migrate("db/sample") }

        DriverManager
            .getConnection(
                spring["spring.datasource.url"],
                spring["spring.datasource.username"],
                spring["spring.datasource.password"],
            ).use { connection ->
                val row =
                    connection.createStatement().executeQuery(
                        "SELECT (SELECT count(*) FROM sample), rolsuper, current_setting('wal_level') " +
                            "FROM pg_roles WHERE rolname = current_user",
                    )
                row.next()
                row.getInt(1) shouldBe 1
                row.getBoolean(2) shouldBe false
                row.getString(3) shouldBe "logical"
            }
    }

    @Test
    fun `Kafka starts and Spring gets its address`() {
        val spring = registered(TestKafka::register)

        spring["spring.kafka.bootstrap-servers"] shouldBe TestKafka.bootstrapServers
        spring["spring.kafka.consumer.value-deserializer"].orEmpty() shouldContain "ByteArrayDeserializer"
    }

    @Test
    fun `the relay publishes committed outbox inserts with Debezium's topic, key and headers`() {
        TestPostgres.migrate("db/sample")
        val id = "0193e0a0-0000-7000-8000-000000000001"
        val values = "'$id', '$id', 'shop.order.v1', 'order-1', 'OrderPlaced', '\\x0102', NULL"
        KafkaConsumer(
            mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers, "group.id" to "relay-test"),
            StringDeserializer(),
            ByteArrayDeserializer(),
        ).use { consumer ->
            OutboxRelay().use { relay ->
                TestPostgres.connect().use { it.createStatement().execute("INSERT INTO outbox VALUES ($values)") }
                relay.forward() shouldBe 1
                relay.forward() shouldBe 0
            }
            val partitions =
                consumer
                    .partitionsFor(
                        "vivara.shop.order.v1",
                    ).map { TopicPartition(it.topic(), it.partition()) }
            consumer.assign(partitions)
            consumer.seekToBeginning(partitions)

            val record = consumer.poll(Duration.ofSeconds(20)).single()

            record.key() shouldBe "order-1"
            record.value().toList() shouldBe listOf<Byte>(1, 2)
            record.headers().associate { it.key() to it.value().decodeToString() } shouldBe
                mapOf("id" to id, "tenant_id" to id, "type" to "OrderPlaced")
        }
    }

    @Test
    fun `a person is written into every table and found where they are left`() {
        TestPostgres.migrate("db/sample")
        val (person, tenant) = List(2) { UUID.randomUUID() }
        val sql =
            """
            DROP TABLE sample;
            CREATE TABLE product (id uuid PRIMARY KEY, tenant_id uuid NOT NULL);
            CREATE TABLE purchase (id uuid PRIMARY KEY, buyer uuid, seller uuid, product_id uuid REFERENCES product,
              shop uuid, state text CHECK (state IN ('PAID')), number bigint GENERATED ALWAYS AS IDENTITY);
            """.trimIndent()
        TestPostgres.connect().use { it.createStatement().execute(sql) }

        PersonTraces.scatter(person, tenant, notPeople = setOf("shop"))

        PersonTraces.of(person) shouldBe setOf("purchase")
        PersonTraces.of(tenant) shouldBe setOf("product")
        TestPostgres.connect().use {
            it.createStatement().execute("UPDATE purchase SET buyer = NULL WHERE shop <> '$person'")
            PersonTraces.of(person) shouldBe setOf("purchase")
            it.createStatement().execute("UPDATE purchase SET seller = NULL")
        }
        PersonTraces.of(person) shouldBe emptySet()
        val wrong = "INSERT INTO purchase (id, state) VALUES (gen_random_uuid(), 'LOST')"
        TestPostgres.connect().use { it.createStatement().execute(wrong) }
        PersonTraces.restoreChecks()
        shouldThrow<SQLException> { TestPostgres.connect().use { it.createStatement().execute(wrong) } }
    }
}
