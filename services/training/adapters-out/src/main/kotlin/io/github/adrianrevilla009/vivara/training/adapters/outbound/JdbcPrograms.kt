package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.training.application.Assignments
import io.github.adrianrevilla009.vivara.training.application.Exercises
import io.github.adrianrevilla009.vivara.training.application.Programs
import io.github.adrianrevilla009.vivara.training.domain.Assignment
import io.github.adrianrevilla009.vivara.training.domain.AssignmentId
import io.github.adrianrevilla009.vivara.training.domain.Equipment
import io.github.adrianrevilla009.vivara.training.domain.Exercise
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.ExerciseName
import io.github.adrianrevilla009.vivara.training.domain.Measure
import io.github.adrianrevilla009.vivara.training.domain.Muscle
import io.github.adrianrevilla009.vivara.training.domain.Person
import io.github.adrianrevilla009.vivara.training.domain.Program
import io.github.adrianrevilla009.vivara.training.domain.ProgramId
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet

@Repository
class JdbcExercises(
    private val jdbc: JdbcClient,
) : Exercises {
    override fun all(): List<Exercise> =
        jdbc
            .sql("SELECT * FROM exercise ORDER BY coalesce(name, name_en), id")
            .query { row, _ -> row.exercise() }
            .list()

    override fun add(exercise: Exercise) {
        val name = checkNotNull(exercise.name as? ExerciseName.Own) { "Everybody's come with the migrations" }.name
        jdbc
            .sql(
                """
                INSERT INTO exercise (id, tenant_id, name, measure, muscles, equipment)
                VALUES (:id, $TENANT, :name, :measure, string_to_array(:muscles, ','), :equipment)
                """.trimIndent(),
            ).param("id", exercise.id.value)
            .param("name", name.value)
            .param("measure", exercise.measure.name)
            .param("muscles", exercise.muscles.joinToString(","))
            .param("equipment", exercise.equipment.name)
            .update()
    }

    override fun retire(id: ExerciseId): Boolean =
        jdbc.sql("UPDATE exercise SET retired = true WHERE id = :id").param("id", id.value).update() == 1

    private fun ResultSet.exercise() =
        Exercise(
            ExerciseId(uuid("id")),
            if (getString("name") == null) {
                ExerciseName.Everybodys(label("name_en"), label("name_es"))
            } else {
                ExerciseName.Own(label("name"))
            },
            Measure.valueOf(getString("measure")),
            (getArray("muscles").array as Array<*>).mapTo(linkedSetOf()) { Muscle.valueOf("$it") },
            Equipment.valueOf(getString("equipment")),
            getBoolean("retired"),
        )
}

@Repository
class JdbcPrograms(
    private val jdbc: JdbcClient,
) : Programs {
    override fun all(): List<Program> =
        jdbc.sql("SELECT * FROM program ORDER BY title, id").query { row, _ -> row.program() }.list()

    override fun find(id: ProgramId): Program? =
        jdbc
            .sql("SELECT * FROM program WHERE id = :id")
            .param("id", id.value)
            .query { row, _ -> row.program() }
            .optional()
            .orElse(null)

    override fun save(program: Program) {
        jdbc
            .sql(
                """
                INSERT INTO program (id, tenant_id, title, sessions) VALUES (:id, $TENANT, :title, :sessions::jsonb)
                ON CONFLICT (id) DO UPDATE SET title = excluded.title, sessions = excluded.sessions
                """.trimIndent(),
            ).param("id", program.id.value)
            .param("title", program.title.value)
            .param("sessions", program.sessions.toStored())
            .update()
    }

    override fun remove(id: ProgramId): Boolean =
        jdbc.sql("DELETE FROM program WHERE id = :id").param("id", id.value).update() == 1

    private fun ResultSet.program() = Program(ProgramId(uuid("id")), label("title"), sessions())
}

@Repository
class JdbcAssignments(
    private val jdbc: JdbcClient,
) : Assignments {
    override fun all(): List<Assignment> = jdbc.sql("$SELECT ORDER BY starts_on DESC, id").query(::read).list()

    override fun of(person: ActorId): List<Assignment> =
        jdbc
            .sql("$SELECT WHERE person_id = :person ORDER BY starts_on DESC, id")
            .param("person", person.value)
            .query(::read)
            .list()

    override fun find(id: AssignmentId): Assignment? =
        jdbc
            .sql("$SELECT WHERE id = :id")
            .param("id", id.value)
            .query(::read)
            .optional()
            .orElse(null)

    override fun add(assignment: Assignment) {
        jdbc
            .sql(
                """
                INSERT INTO assignment (id, tenant_id, person_id, person_name, title, starts_on, sessions)
                VALUES (:id, $TENANT, :person, :name, :title, :startsOn, :sessions::jsonb)
                """.trimIndent(),
            ).param("id", assignment.id.value)
            .param("person", assignment.person.id.value)
            .param("name", assignment.person.name.value)
            .param("title", assignment.title.value)
            .param("startsOn", assignment.startsOn)
            .param("sessions", assignment.sessions.toStored())
            .update()
    }

    override fun remove(id: AssignmentId) {
        jdbc.sql("DELETE FROM assignment WHERE id = :id").param("id", id.value).update()
    }

    override fun tick(
        id: AssignmentId,
        place: Int,
        workout: WorkoutId,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO session_done (assignment_id, place, tenant_id, workout_id)
                VALUES (:id, :place, $TENANT, :workout)
                ON CONFLICT (assignment_id, place) DO UPDATE SET workout_id = excluded.workout_id
                """.trimIndent(),
            ).param("id", id.value)
            .param("place", place)
            .param("workout", workout.value)
            .update()
    }

    @Suppress("UnusedParameter") // as Spring calls it
    private fun read(
        row: ResultSet,
        number: Int,
    ) = Assignment(
        AssignmentId(row.uuid("id")),
        row.label("title"),
        Person(ActorId(row.uuid("person_id")), row.label("person_name")),
        row.day("starts_on"),
        row.sessions(),
        (row.getArray("done").array as Array<*>).mapTo(sortedSetOf()) { it as Int },
    )

    private companion object {
        const val SELECT =
            "SELECT *, ARRAY(SELECT place FROM session_done d WHERE d.assignment_id = assignment.id) AS done " +
                "FROM assignment"
    }
}
