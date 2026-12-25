package io.github.adrianrevilla009.vivara.platform.testing.containers

import java.sql.Connection
import java.util.UUID

/**
 * Proves that an erasure forgets nobody by halves. [scatter] writes a person into every table, also one
 * that was added yesterday, and [of] says which tables still name them.
 */
object PersonTraces {
    /**
     * Adds a row to every table of the service, with [person] in every column of ids but the own id,
     * references and [notPeople]. A table that names several people, such as a client and a professional, gets
     * one more row for each of them, with somebody else in the other columns. Checks of the tables do not hold for
     * these rows.
     */
    fun scatter(
        person: UUID,
        tenant: UUID,
        notPeople: Set<String> = emptySet(),
    ) = TestPostgres.connectAsAdministrator().use { connection ->
        connection.run("SET session_replication_role = replica") // no triggers and no references
        connection.rows(CHECKS).forEach { check ->
            val (table, name) = check
            connection.run("ALTER TABLE $table DROP CONSTRAINT \"$name\"")
            dropped += check
        }
        val everybody = UUID.randomUUID() // the same everywhere, so that references lead to each other
        val ids = mutableMapOf<String, UUID>()
        val columns = connection.rows(COLUMNS).groupBy { it[0] }
        columns.filterKeys { it !in PLATFORM_TABLES }.forEach { (table, all) ->
            val people =
                all
                    .filter { it[TYPE] == "uuid" && it[KEY] == "f" && it[COLUMN] !in notPeople + "tenant_id" }
                    .map { it[COLUMN] }
            val rows = listOf(everybody to people) + people.map { ids.getOrPut(it, UUID::randomUUID) to listOf(it) }
            rows.take(if (people.size > 1) rows.size else 1).forEach { (id, here) ->
                val row = all.associate { it[COLUMN] to sample(it, person, id) }
                val known = here.associateWith { "'$person'" } + ("tenant_id" to "'$tenant'")
                connection.add(table, row + known.filterKeys { it in row })
            }
        }
    }

    /** Call it after the last test of the class: other classes use the same database and want its checks. */
    fun restoreChecks() =
        TestPostgres.connectAsAdministrator().use { connection ->
            dropped.forEach { (table, name, rule) ->
                // The rows of this class may stay as they are.
                val later = rule.removeSuffix(NOT_VALID) + NOT_VALID
                connection.run("ALTER TABLE $table ADD CONSTRAINT \"$name\" $later")
            }
            dropped.clear()
        }

    /** The tables in which the id of [person] is written anywhere. */
    fun of(person: UUID): Set<String> =
        TestPostgres.connectAsAdministrator().use { connection ->
            connection
                .rows("SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> '$OF_TESTS'")
                .map { it[0] }
                .filter {
                    connection
                        .rows(
                            "SELECT 1 FROM \"$it\" t WHERE t::text LIKE '%$person%' LIMIT 1",
                        ).isNotEmpty()
                }.toSet()
        }

    private fun sample(
        column: List<String>,
        person: UUID,
        id: UUID,
    ) = when (val type = column[TYPE]) {
        "uuid[]" -> "'{$person}'"
        "uuid" -> if (column[KEY] == "t") "'$id'" else "gen_random_uuid()"
        else -> SAMPLES.getOrElse(type) { error("No sample of the type $type") }
    }

    private fun Connection.add(
        table: String,
        row: Map<String, String>,
    ) {
        val names = row.keys.joinToString { "\"$it\"" }
        run("INSERT INTO \"$table\" ($names) VALUES (${row.values.joinToString()})")
    }

    private fun Connection.run(sql: String) = createStatement().use { it.execute(sql) }

    private fun Connection.rows(sql: String): List<List<String>> =
        createStatement().use { statement ->
            val rows = statement.executeQuery(sql)
            val width = rows.metaData.columnCount
            generateSequence { if (rows.next()) List(width) { rows.getString(it + 1) } else null }.toList()
        }

    private val dropped = mutableListOf<List<String>>()
    private const val NOT_VALID = " NOT VALID"
    private const val COLUMN = 1
    private const val TYPE = 2
    private const val KEY = 3

    /** Made by other tests of the same database to see what left through the outbox. */
    private const val OF_TESTS = "passed"
    private val PLATFORM_TABLES = setOf(OF_TESTS, "outbox", "inbox", "idempotency_key", "flyway_schema_history")

    private const val CHECKS =
        "SELECT conrelid::regclass::text, conname, pg_get_constraintdef(oid) FROM pg_constraint " +
            "WHERE contype = 'c' AND connamespace = 'public'::regnamespace AND conrelid <> 0"

    /** What can be written: table, column, type, and whether it is the id of the row or a reference. */
    private const val COLUMNS =
        "SELECT c.relname, a.attname, format_type(a.atttypid, NULL), " +
            "a.attname = 'id' OR a.attname <> 'person_id' AND EXISTS (SELECT FROM pg_constraint k " +
            "WHERE k.conrelid = c.oid AND k.contype = 'f' " +
            "AND k.conkey = ARRAY[a.attnum]) " +
            "FROM pg_class c JOIN pg_attribute a ON a.attrelid = c.oid " +
            "WHERE c.relkind = 'r' AND c.relnamespace = 'public'::regnamespace AND a.attnum > 0 " +
            "AND NOT a.attisdropped AND a.attgenerated = '' AND a.attidentity = '' ORDER BY c.relname, a.attnum"

    private val SAMPLES =
        mapOf(
            "text" to "gen_random_uuid()::text",
            "character" to "'1'",
            "text[]" to "'{}'",
            "integer" to "1",
            "integer[]" to "'{}'",
            "bigint" to "1",
            "numeric" to "1",
            "boolean" to "true",
            "jsonb" to "'{}'",
            "bytea" to "'\\x00'",
            "date" to "current_date",
            "time without time zone" to "'12:00'",
            "timestamp with time zone" to "now()",
            "tstzrange" to "tstzrange(now(), now() + interval '1 hour')",
        )
}
