package io.github.adrianrevilla009.vivara.platform.testing.containers

import org.flywaydb.core.Flyway
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.mongodb.MongoDBContainer
import org.testcontainers.postgresql.PostgreSQLContainer
import java.sql.Connection
import java.sql.DriverManager

/** Adds a Spring property; it forwards to a `DynamicPropertyRegistry`. */
typealias PropertySink = (String, () -> Any) -> Unit

/**
 * One PostgreSQL for all tests of a module, started on first use. Tests run
 * as a role that owns the database but is no superuser, as in the cluster:
 * a superuser would silently bypass row-level security.
 */
object TestPostgres {
    private const val APP = "app"

    private val container: PostgreSQLContainer by lazy {
        PostgreSQLContainer("postgres:17.7-alpine")
            .withCommand("postgres", "-c", "wal_level=logical", "-c", "fsync=off")
            .apply {
                start()
                createConnection("").use { connection ->
                    connection.createStatement().use {
                        it.execute("CREATE ROLE $APP LOGIN REPLICATION PASSWORD '$APP'")
                        it.execute("CREATE DATABASE $APP OWNER $APP")
                    }
                }
            }
    }

    private val url get() = "jdbc:postgresql://${container.host}:${container.firstMappedPort}/$APP"

    /** Points Spring's data source at the container. */
    fun register(add: PropertySink) {
        add("spring.datasource.url") { url }
        add("spring.datasource.username") { APP }
        add("spring.datasource.password") { APP }
    }

    /** A connection as the service's role. */
    fun connect(): Connection = DriverManager.getConnection(url, APP, APP)

    /** A connection that row-level security does not hold back. */
    internal fun connectAsAdministrator(): Connection =
        DriverManager.getConnection(url, container.username, container.password)

    /** Drops everything and runs the migrations under the given classpath locations. */
    fun migrate(vararg locations: String) {
        val flyway =
            Flyway
                .configure()
                .dataSource(url, APP, APP)
                .configuration(mapOf("flyway.locations" to locations.joinToString(",") { "classpath:$it" }))
                .cleanDisabled(false)
                .load()
        dropPublications() // Flyway's clean leaves them behind
        flyway.clean()
        flyway.migrate()
    }

    private fun dropPublications() {
        connect().use { connection ->
            connection.createStatement().use {
                it.execute(
                    "DO $$ DECLARE p text; BEGIN FOR p IN SELECT pubname FROM pg_publication LOOP " +
                        "EXECUTE format('DROP PUBLICATION %I', p); END LOOP; END $$",
                )
            }
        }
    }
}

/** One Kafka broker for all tests of a module, started on first use. */
object TestKafka {
    private val container: KafkaContainer by lazy { KafkaContainer("apache/kafka:4.4.0").apply { start() } }

    val bootstrapServers: String get() = container.bootstrapServers

    /** Points Spring at the broker, with the byte-array values every listener takes. */
    fun register(add: PropertySink) {
        add("spring.kafka.bootstrap-servers") { bootstrapServers }
        add("spring.kafka.consumer.auto-offset-reset") { "earliest" }
        add(
            "spring.kafka.consumer.value-deserializer",
        ) { "org.apache.kafka.common.serialization.ByteArrayDeserializer" }
    }
}

/** One MongoDB for all tests of a module, started on first use: a replica set of one, so it has transactions. */
object TestMongo {
    private val container: MongoDBContainer by lazy {
        MongoDBContainer("mongo:8.0.40").withReplicaSet().apply { start() }
    }

    val uri: String get() = container.replicaSetUrl

    /** Points Spring's client at the container. */
    fun register(add: PropertySink) = add("spring.mongodb.uri") { uri }
}
