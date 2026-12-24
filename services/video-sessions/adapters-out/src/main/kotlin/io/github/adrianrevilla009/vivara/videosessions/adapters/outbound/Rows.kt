package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.videosessions.domain.Hours
import io.github.adrianrevilla009.vivara.videosessions.domain.Label
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import io.github.adrianrevilla009.vivara.videosessions.domain.Question
import org.springframework.jdbc.core.simple.JdbcClient
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule
import tools.jackson.module.kotlin.readValue
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.util.UUID

/** The tenant of the transaction, which the policies of the tables compare with too. */
internal const val TENANT = "current_setting('app.tenant_id')::uuid"

internal val JSON: JsonMapper = JsonMapper.builder().addModule(kotlinModule()).build()

internal fun ResultSet.uuid(column: String): UUID = getObject(column, UUID::class.java)

internal fun ResultSet.instant(column: String): Instant = getTimestamp(column).toInstant()

internal fun ResultSet.label(column: String): Label = checkNotNull(Label.of(getString(column))) { "A stored name" }

internal fun ResultSet.person(
    id: String,
    name: String,
) = Person(ActorId(uuid(id)), label(name))

internal fun ResultSet.questions(): List<Question> =
    JSON.readValue<List<String>>(getString("questions")).map { checkNotNull(Question.of(it)) { "A stored question" } }

internal fun List<Question>.toJson(): String = JSON.writeValueAsString(map { it.value })

internal data class StoredHours(
    val day: String,
    val from: String,
    val to: String,
)

internal fun List<Hours>.toStored(): String =
    JSON.writeValueAsString(map { StoredHours(it.day.name, "${it.from}", "${it.to}") })

internal fun ResultSet.hours(): List<Hours> =
    JSON.readValue<List<StoredHours>>(getString("hours")).map {
        Hours(DayOfWeek.valueOf(it.day), LocalTime.parse(it.from), LocalTime.parse(it.to))
    }

internal fun Instant.sql(): Timestamp = Timestamp.from(this)

/** Waits for others with the same [name]; held until the transaction ends. */
internal fun JdbcClient.lock(
    name: String,
    shared: Boolean = false,
) {
    val function = if (shared) "pg_advisory_xact_lock_shared" else "pg_advisory_xact_lock"
    sql("SELECT 1 FROM $function(hashtextextended(:name, 0))").param("name", name).query(Int::class.java).single()
}
