package io.github.adrianrevilla009.vivara.training.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.training.domain.Assignment
import io.github.adrianrevilla009.vivara.training.domain.AssignmentId
import io.github.adrianrevilla009.vivara.training.domain.Exercise
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Person
import io.github.adrianrevilla009.vivara.training.domain.Program
import io.github.adrianrevilla009.vivara.training.domain.ProgramId
import io.github.adrianrevilla009.vivara.training.domain.Session
import java.time.LocalDate

/** The exercises everybody can choose from. */
class KeepExercises(
    private val work: Work,
    private val log: CommandLog,
    private val exercises: Exercises,
    time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Retired ones too, because old workouts name them. */
    fun all(context: RequestContext): List<Exercise> = work.run(context.tenantId, context.person) { exercises.all() }

    /** [exercise] gets its id here. */
    fun add(
        context: RequestContext,
        key: IdempotencyKey,
        exercise: (ExerciseId) -> Exercise,
    ): Outcome<Refusal, ExerciseId> =
        context.ifStaff {
            work.run(context.tenantId, context.person) {
                val same = exercise(ExerciseId(NO_ID))
                log
                    .once(context.tenantId, key, Fingerprint.of(context.actor, "exercise", "$same")) {
                        if (exercises.all().count { it.isOwn && !it.retired } >= MOST) {
                            refused(Refusal.TOO_MANY)
                        } else {
                            val id = ExerciseId(ids.next())
                            exercises.add(exercise(id))
                            Outcome.success("$id")
                        }
                    }.map(ExerciseId::parse)
            }
        }

    fun retire(
        context: RequestContext,
        id: ExerciseId,
    ): Outcome<Refusal, Unit> =
        context.ifStaff {
            work.run(context.tenantId, context.person) {
                if (exercises.retire(id)) Outcome.success(Unit) else refused(Refusal.NOT_FOUND)
            }
        }

    companion object {
        const val MOST = 300
    }
}

/** Plans that staff write. */
class KeepPrograms(
    private val work: Work,
    private val log: CommandLog,
    private val programs: Programs,
    private val exercises: Exercises,
    time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun all(context: RequestContext): Outcome<Refusal, List<Program>> =
        context.ifStaff { work.run(context.tenantId, context.person) { Outcome.success(programs.all()) } }

    fun find(
        context: RequestContext,
        id: ProgramId,
    ): Outcome<Refusal, Program> =
        context.ifStaff {
            work.run(context.tenantId, context.person) {
                programs.find(id)?.let { Outcome.success(it) } ?: refused(Refusal.NOT_FOUND)
            }
        }

    fun add(
        context: RequestContext,
        key: IdempotencyKey,
        title: Label,
        sessions: List<Session>,
    ): Outcome<Refusal, ProgramId> =
        context.ifStaff {
            work.run(context.tenantId, context.person) {
                val same = "$title ${sessions.map { it to it.note.value }}"
                log
                    .once(context.tenantId, key, Fingerprint.of(context.actor, "program", same)) {
                        if (programs.all().size >= MOST) {
                            refused(Refusal.TOO_MANY)
                        } else {
                            checked(sessions).map {
                                val id = ProgramId(ids.next())
                                programs.save(Program(id, title, Program.inOrder(sessions)))
                                "$id"
                            }
                        }
                    }.map(ProgramId::parse)
            }
        }

    fun change(
        context: RequestContext,
        program: Program,
    ): Outcome<Refusal, Unit> =
        context.ifStaff {
            work.run(context.tenantId, context.person) {
                if (programs.find(program.id) == null) {
                    refused(Refusal.NOT_FOUND)
                } else {
                    checked(program.sessions).map { programs.save(program) }
                }
            }
        }

    fun remove(
        context: RequestContext,
        id: ProgramId,
    ): Outcome<Refusal, Unit> =
        context.ifStaff {
            work.run(context.tenantId, context.person) {
                if (programs.remove(id)) Outcome.success(Unit) else refused(Refusal.NOT_FOUND)
            }
        }

    private fun checked(sessions: List<Session>): Outcome<Refusal, Unit> {
        val known = exercises.all().mapTo(mutableSetOf()) { it.id }
        val fits = sessions.flatMap { it.work }.all { it.exercise in known }
        return if (fits) Outcome.success(Unit) else refused(Refusal.UNKNOWN_EXERCISE)
    }

    companion object {
        const val MOST = 200
    }
}

/** Gives programs to people. Staff see how far somebody is, and nothing of what they did. */
@Suppress("LongParameterList") // the ports of the use case
class GivePrograms(
    private val work: Work,
    private val log: CommandLog,
    private val programs: Programs,
    private val assignments: Assignments,
    private val members: Members,
    private val trail: Trail,
    time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun give(
        context: RequestContext,
        key: IdempotencyKey,
        id: ProgramId,
        person: Person,
        startsOn: LocalDate,
    ): Outcome<Refusal, AssignmentId> =
        context.ifStaff {
            work.run(context.tenantId, context.person) {
                val same = Fingerprint.of(context.actor, "assignment", "$id $person $startsOn")
                log
                    .once(context.tenantId, key, same) { add(id, person, startsOn).map { "$it" } }
                    .map(AssignmentId::parse)
            }
        }

    private fun add(
        id: ProgramId,
        person: Person,
        startsOn: LocalDate,
    ): Outcome<Refusal, AssignmentId> {
        val program = programs.find(id)
        return when {
            program == null -> {
                refused(Refusal.NOT_FOUND)
            }

            members.hasLeft(person.id) -> {
                refused(Refusal.NOT_A_MEMBER)
            }

            assignments.of(person.id).size >= MOST_OF_ONE -> {
                refused(Refusal.TOO_MANY)
            }

            else -> {
                val given = Assignment(AssignmentId(ids.next()), program.title, person, startsOn, program.sessions)
                assignments.add(given)
                Outcome.success(given.id)
            }
        }
    }

    fun given(context: RequestContext): Outcome<Refusal, List<Assignment>> =
        context.ifStaff {
            work.run(context.tenantId, context.person) {
                trail.sawAssignments(context.tenantId, context.actor)
                Outcome.success(assignments.all())
            }
        }

    fun mine(context: RequestContext): List<Assignment> =
        work.run(context.tenantId, context.person) { assignments.of(context.person) }

    /** For the person who has it, and for staff. */
    fun end(
        context: RequestContext,
        id: AssignmentId,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            val found = assignments.find(id)
            if (found == null || (found.person.id != context.person && TRAINING_MANAGE !in context.permissions)) {
                refused(Refusal.NOT_FOUND)
            } else {
                Outcome.success(assignments.remove(id))
            }
        }

    companion object {
        const val MOST_OF_ONE = 10
    }
}
