package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.training.domain.Effort
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.Grams
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Metres
import io.github.adrianrevilla009.vivara.training.domain.Note
import io.github.adrianrevilla009.vivara.training.domain.Reps
import io.github.adrianrevilla009.vivara.training.domain.Seconds
import io.github.adrianrevilla009.vivara.training.domain.Session
import io.github.adrianrevilla009.vivara.training.domain.Work
import org.springframework.jdbc.core.simple.JdbcClient
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule
import tools.jackson.module.kotlin.readValue
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** The tenant and the person of the transaction, which the policies of the tables compare with too. */
internal const val TENANT = "current_setting('app.tenant_id')::uuid"
internal const val PERSON = "current_setting('app.person_id')::uuid"

internal val JSON: JsonMapper = JsonMapper.builder().addModule(kotlinModule()).build()

internal fun ResultSet.uuid(column: String): UUID = getObject(column, UUID::class.java)

internal fun ResultSet.day(column: String): LocalDate = getObject(column, LocalDate::class.java)

internal fun ResultSet.intOrNull(column: String): Int? = getInt(column).takeUnless { wasNull() }

internal fun ResultSet.label(column: String): Label = checkNotNull(Label.of(getString(column))) { "A stored name" }

internal fun ResultSet.note(column: String): Note = checkNotNull(Note.of(getString(column))) { "A stored text" }

internal fun Instant.sql(): Timestamp = Timestamp.from(this)

/** Waits for others with the same [name]; held until the transaction ends. */
internal fun JdbcClient.lock(
    name: String,
    shared: Boolean = false,
) {
    val function = if (shared) "pg_advisory_xact_lock_shared" else "pg_advisory_xact_lock"
    sql("SELECT 1 FROM $function(hashtextextended(:name, 0))").param("name", name).query(Int::class.java).single()
}

internal data class StoredWork(
    val exercise: UUID,
    val sets: Int,
    val reps: Int?,
    val grams: Int?,
    val seconds: Int?,
    val metres: Int?,
    val effort: Int?,
)

internal data class StoredSession(
    val week: Int,
    val day: Int,
    val title: String,
    val note: String,
    val work: List<StoredWork>,
)

internal fun List<Session>.toStored(): String =
    JSON.writeValueAsString(
        map { session ->
            StoredSession(
                session.week,
                session.day,
                session.title.value,
                session.note.value,
                session.work.map {
                    StoredWork(
                        it.exercise.value,
                        it.sets,
                        it.reps?.value,
                        it.load?.value,
                        it.time?.value,
                        it.distance?.value,
                        it.effort?.value,
                    )
                },
            )
        },
    )

internal fun ResultSet.sessions(): List<Session> =
    JSON.readValue<List<StoredSession>>(getString("sessions")).map { stored ->
        Session(
            stored.week,
            stored.day,
            checkNotNull(Label.of(stored.title)) { "A stored name" },
            checkNotNull(Note.of(stored.note)) { "A stored text" },
            stored.work.map {
                Work(
                    ExerciseId(it.exercise),
                    it.sets,
                    it.reps?.let(::Reps),
                    it.grams?.let(::Grams),
                    it.seconds?.let(::Seconds),
                    it.metres?.let(::Metres),
                    it.effort?.let(::Effort),
                )
            },
        )
    }
