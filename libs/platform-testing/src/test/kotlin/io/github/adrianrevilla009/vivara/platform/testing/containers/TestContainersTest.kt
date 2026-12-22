package io.github.adrianrevilla009.vivara.platform.testing.containers

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.sql.DriverManager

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
}
