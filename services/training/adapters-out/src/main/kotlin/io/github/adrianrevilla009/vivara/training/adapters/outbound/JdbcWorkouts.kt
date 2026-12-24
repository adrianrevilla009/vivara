package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.training.application.FoundWorkouts
import io.github.adrianrevilla009.vivara.training.application.Workouts
import io.github.adrianrevilla009.vivara.training.domain.Effort
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.FoundWorkout
import io.github.adrianrevilla009.vivara.training.domain.Grams
import io.github.adrianrevilla009.vivara.training.domain.Measured
import io.github.adrianrevilla009.vivara.training.domain.Metres
import io.github.adrianrevilla009.vivara.training.domain.Reps
import io.github.adrianrevilla009.vivara.training.domain.Seconds
import io.github.adrianrevilla009.vivara.training.domain.Source
import io.github.adrianrevilla009.vivara.training.domain.WorkSet
import io.github.adrianrevilla009.vivara.training.domain.Workout
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** The policies of the tables show a person their own rows only; no query here repeats them. */
@Repository
class JdbcWorkouts(
    private val jdbc: JdbcClient,
) : Workouts {
    override fun between(
        from: LocalDate,
        to: LocalDate,
        limit: Int,
    ): List<Workout> =
        jdbc
            .sql(
                """
                SELECT * FROM workout WHERE done_on BETWEEN :from AND :to ORDER BY done_on DESC, id DESC LIMIT :limit
                """.trimIndent(),
            ).param("from", from)
            .param("to", to)
            .param("limit", limit)
            .query { row, _ -> row.workout() }
            .list()
            .withSets()

    override fun having(exercises: Set<ExerciseId>): List<Workout> =
        if (exercises.isEmpty()) {
            emptyList()
        } else {
            jdbc
                .sql(
                    """
                    SELECT * FROM workout WHERE id IN (SELECT workout_id FROM work_set WHERE exercise_id IN (:exercises))
                    ORDER BY done_on, id
                    """.trimIndent(),
                ).param("exercises", exercises.map { it.value })
                .query { row, _ -> row.workout() }
                .list()
                .withSets()
        }

    override fun days(): List<LocalDate> =
        jdbc
            .sql("SELECT DISTINCT done_on FROM workout")
            .query(LocalDate::class.java)
            .list()
            .filterNotNull()

    override fun find(id: WorkoutId): Workout? =
        jdbc
            .sql("SELECT * FROM workout WHERE id = :id")
            .param("id", id.value)
            .query { row, _ -> row.workout() }
            .list()
            .withSets()
            .singleOrNull()

    override fun save(workout: Workout) {
        jdbc.store(workout, null)
        jdbc.sql("DELETE FROM work_set WHERE workout_id = :id").param("id", workout.id.value).update()
        workout.sets.forEachIndexed { place, set -> add(workout, place, set) }
    }

    private fun add(
        workout: Workout,
        place: Int,
        set: WorkSet,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO work_set (workout_id, place, tenant_id, person_id, exercise_id, reps, grams, seconds, metres,
                  effort)
                VALUES (:id, :place, $TENANT, :person, :exercise, :reps, :grams, :seconds, :metres, :effort)
                """.trimIndent(),
            ).param("id", workout.id.value)
            .param("place", place)
            .param("person", workout.person.value)
            .param("exercise", set.exercise.value)
            .param("reps", set.reps?.value)
            .param("grams", set.load?.value)
            .param("seconds", set.time?.value)
            .param("metres", set.distance?.value)
            .param("effort", set.effort?.value)
            .update()
    }

    override fun remove(id: WorkoutId): Boolean =
        jdbc.sql("DELETE FROM workout WHERE id = :id").param("id", id.value).update() == 1

    private fun List<Workout>.withSets(): List<Workout> {
        if (isEmpty()) return this
        val sets =
            jdbc
                .sql("SELECT * FROM work_set WHERE workout_id IN (:ids) ORDER BY workout_id, place")
                .param("ids", map { it.id.value })
                .query { row, _ -> row.uuid("workout_id") to row.set() }
                .list()
                .groupBy(Pair<UUID, WorkSet>::first, Pair<UUID, WorkSet>::second)
        return map { it.copy(sets = sets[it.id.value].orEmpty()) }
    }
}

@Repository
class JdbcFoundWorkouts(
    private val jdbc: JdbcClient,
) : FoundWorkouts {
    override fun lock(person: ActorId) = jdbc.lock("import:$person")

    override fun starts(
        from: Instant,
        to: Instant,
    ): List<Instant> =
        jdbc
            .sql("SELECT started_at FROM workout WHERE started_at BETWEEN :from AND :to")
            .param("from", from.sql())
            .param("to", to.sql())
            .query { row, _ -> row.getTimestamp(1).toInstant() }
            .list()

    override fun add(
        workout: Workout,
        found: FoundWorkout,
    ) = jdbc.store(workout, found.startedAt)
}

private fun JdbcClient.store(
    workout: Workout,
    startedAt: Instant?,
) {
    sql(
        """
        INSERT INTO workout (id, tenant_id, person_id, done_on, title, seconds, note, source, metres, kcal,
          heart_rate, started_at)
        VALUES (:id, $TENANT, :person, :on, :title, :seconds, :note, :source, :metres, :kcal, :heartRate,
          :startedAt)
        ON CONFLICT (id) DO UPDATE SET done_on = excluded.done_on, title = excluded.title,
          seconds = excluded.seconds, note = excluded.note
        """.trimIndent(),
    ).param("id", workout.id.value)
        .param("person", workout.person.value)
        .param("on", workout.on)
        .param("title", workout.title.value)
        .param("seconds", workout.time?.value)
        .param("note", workout.note.value)
        .param("source", workout.source.name)
        .param("metres", workout.measured.distance?.value)
        .param("kcal", workout.measured.kcal)
        .param("heartRate", workout.measured.averageHeartRate)
        .param("startedAt", startedAt?.sql())
        .update()
}

private fun ResultSet.workout() =
    Workout(
        WorkoutId(uuid("id")),
        ActorId(uuid("person_id")),
        day("done_on"),
        label("title"),
        emptyList(),
        intOrNull("seconds")?.let(::Seconds),
        note("note"),
        Source.valueOf(getString("source")),
        Measured(intOrNull("metres")?.let(::Metres), intOrNull("kcal"), intOrNull("heart_rate")),
    )

private fun ResultSet.set() =
    WorkSet(
        ExerciseId(uuid("exercise_id")),
        intOrNull("reps")?.let(::Reps),
        intOrNull("grams")?.let(::Grams),
        intOrNull("seconds")?.let(::Seconds),
        intOrNull("metres")?.let(::Metres),
        intOrNull("effort")?.let(::Effort),
    )
