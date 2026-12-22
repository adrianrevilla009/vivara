package io.github.adrianrevilla009.vivara.platform.testing.containers

import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringSerializer
import java.util.HexFormat

/**
 * Does Debezium's job in a test: reads outbox inserts from the write-ahead
 * log of [TestPostgres] and publishes them to [TestKafka] with the same topic,
 * key and headers. The real connector runs in the end-to-end workflow.
 */
class OutboxRelay : AutoCloseable {
    private val connection = TestPostgres.connect()
    private val producer =
        KafkaProducer(
            mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers),
            StringSerializer(),
            ByteArraySerializer(),
        )

    init {
        query("SELECT pg_create_logical_replication_slot('$SLOT', 'test_decoding', true)")
    }

    /** Publishes what was committed since the last call and returns how many events that was. */
    fun forward(key: String? = null): Int {
        val inserts =
            query("SELECT data FROM pg_logical_slot_get_changes('$SLOT', NULL, NULL)")
                .filter { it.startsWith("table public.outbox: INSERT") }
        inserts.forEach { producer.send(record(it, key)).get() }
        return inserts.size
    }

    private fun record(
        insert: String,
        key: String?,
    ): ProducerRecord<String, ByteArray> {
        val columns = COLUMN.findAll(insert).associate { it.groupValues[1] to it.groupValues[2] }
        val payload = HexFormat.of().parseHex(columns.getValue("payload").removePrefix("\\x"))
        val topic = "vivara.${columns.getValue("aggregatetype")}"
        return ProducerRecord(topic, key ?: columns.getValue("aggregateid"), payload).apply {
            HEADERS.forEach { headers().add(it, columns.getValue(it).toByteArray()) }
        }
    }

    private fun query(sql: String): List<String> =
        connection.createStatement().use { statement ->
            val rows = statement.executeQuery(sql)
            generateSequence { if (rows.next()) rows.getString(1) else null }.toList()
        }

    override fun close() {
        producer.close()
        connection.close() // the slot is temporary and goes with it
    }

    private companion object {
        const val SLOT = "outbox_relay"
        val HEADERS = listOf("id", "tenant_id", "type")
        val COLUMN = Regex("""(\w+)\[\w+]:'([^']*)'""")
    }
}
