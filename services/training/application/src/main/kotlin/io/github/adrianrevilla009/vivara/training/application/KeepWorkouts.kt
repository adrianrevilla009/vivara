package io.github.adrianrevilla009.vivara.training.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.training.domain.AssignmentId
import io.github.adrianrevilla009.vivara.training.domain.Exercise
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Measure
import io.github.adrianrevilla009.vivara.training.domain.Note
import io.github.adrianrevilla009.vivara.training.domain.Point
import io.github.adrianrevilla009.vivara.training.domain.Record
import io.github.adrianrevilla009.vivara.training.domain.Seconds
import io.github.adrianrevilla009.vivara.training.domain.Source
import io.github.adrianrevilla009.vivara.training.domain.Streak
import io.github.adrianrevilla009.vivara.training.domain.WorkSet
import io.github.adrianrevilla009.vivara.training.domain.Workout
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import io.github.adrianrevilla009.vivara.training.domain.progressIn
import io.github.adrianrevilla009.vivara.training.domain.recordsOf
import java.time.LocalDate
import java.time.ZoneOffset

/** A workout as somebody writes it down. */
data class WorkoutDraft(
    val on: LocalDate,
    val title: Label,
    val sets: List<WorkSet>,
    val time: Seconds?,
    val note: Note,
)

/** A session of a program, by its place. */
data class SessionPlace(
    val assignment: AssignmentId,
    val place: Int,
)

data class LoggedWorkout(
    val id: WorkoutId,
    /** What was better than ever before. */
    val records: List<Record>,
)

/** What a person did, and what they are best at. Nobody else reads it. */
class ReadWorkouts(
    private val work: Work,
    private val workouts: Workouts,
    private val exercises: Exercises,
) {
    fun between(
        context: RequestContext,
        from: LocalDate,
        to: LocalDate,
    ): List<Workout> = work.run(context.tenantId, context.person) { workouts.between(from, to, MOST) }

    fun find(
        context: RequestContext,
        id: WorkoutId,
    ): Outcome<Refusal, Workout> =
        work.run(context.tenantId, context.person) {
            workouts.find(id)?.let { Outcome.success(it) } ?: refused(Refusal.NOT_FOUND)
        }

    fun records(context: RequestContext): List<Record> =
        work.run(context.tenantId, context.person) {
            val known = exercises.known()
            recordsOf(workouts.having(known.keys), known)
        }

    fun progress(
        context: RequestContext,
        id: ExerciseId,
    ): Outcome<Refusal, Pair<Measure, List<Point>>> =
        work.run(context.tenantId, context.person) {
            val exercise = exercises.known()[id]
            if (exercise == null) {
                refused(Refusal.NOT_FOUND)
            } else {
                Outcome.success(exercise.measure to exercise.progressIn(workouts.having(setOf(id))))
            }
        }

    fun streak(
        context: RequestContext,
        today: LocalDate,
    ): Streak = work.run(context.tenantId, context.person) { Streak.of(workouts.days(), today) }

    companion object {
        const val MOST = 500
    }
}

/** People write down what they did. */
@Suppress("LongParameterList") // the ports of the use case
class KeepWorkouts(
    private val work: Work,
    private val log: CommandLog,
    private val workouts: Workouts,
    private val exercises: Exercises,
    private val assignments: Assignments,
    private val consents: Consents,
    private val events: TrainingEvents,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun log(
        context: RequestContext,
        key: IdempotencyKey,
        draft: WorkoutDraft,
        session: SessionPlace?,
    ): Outcome<Refusal, LoggedWorkout> =
        work.run(context.tenantId, context.person) {
            val fingerprint = Fingerprint.of(context.actor, "workout", "${draft.hashed()} $session")
            log
                .once(context.tenantId, key, fingerprint) { add(context, draft, session).map { "$it" } }
                .map { LoggedWorkout(WorkoutId.parse(it), bestOf(WorkoutId.parse(it))) }
        }

    private fun add(
        context: RequestContext,
        draft: WorkoutDraft,
        session: SessionPlace?,
    ): Outcome<Refusal, WorkoutId> =
        checked(context, draft).flatMap {
            val planned = session?.let { place -> assignments.find(place.assignment) }
            if (session != null &&
                !(planned?.person?.id == context.person && session.place in planned.sessions.indices)
            ) {
                return@flatMap refused(Refusal.NOT_FOUND)
            }
            val workout = draft.toWorkout(WorkoutId(ids.next()), context)
            workouts.save(workout)
            session?.let { place -> assignments.tick(place.assignment, place.place, workout.id) }
            events.logged(context.tenantId, workout, time.now())
            bestOf(workout.id).distinctBy { best -> best.mark.exercise }.forEach { best ->
                events.best(context.tenantId, context.person, best, time.now())
            }
            Outcome.success(workout.id)
        }

    /** The records that this workout holds now. */
    private fun bestOf(id: WorkoutId): List<Record> {
        val used =
            workouts
                .find(id)
                ?.sets
                .orEmpty()
                .mapTo(mutableSetOf()) { it.exercise }
        return recordsOf(
            workouts.having(used),
            exercises.known(),
        ).filter { it.workout == id && it.mark.exercise in used }
    }

    fun change(
        context: RequestContext,
        id: WorkoutId,
        draft: WorkoutDraft,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            val before = workouts.find(id)
            if (before == null) {
                refused(Refusal.NOT_FOUND)
            } else {
                checked(context, draft).map {
                    // What a watch measured stays; people add what they did.
                    val after = draft.toWorkout(id, context)
                    workouts.save(after.copy(source = before.source, measured = before.measured))
                }
            }
        }

    fun remove(
        context: RequestContext,
        id: WorkoutId,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            if (workouts.remove(id)) Outcome.success(Unit) else refused(Refusal.NOT_FOUND)
        }

    private fun checked(
        context: RequestContext,
        draft: WorkoutDraft,
    ): Outcome<Refusal, Unit> {
        val known = exercises.known()
        return when {
            !consents.hold(context.person) -> refused(Refusal.NO_CONSENT)
            draft.on > time.latestDay() -> refused(Refusal.IN_THE_FUTURE)
            draft.sets.any { it.exercise !in known } -> refused(Refusal.UNKNOWN_EXERCISE)
            draft.sets.any { !known.getValue(it.exercise).fits(it) } -> refused(Refusal.INCOMPLETE_SET)
            else -> Outcome.success(Unit)
        }
    }

    private fun WorkoutDraft.toWorkout(
        id: WorkoutId,
        context: RequestContext,
    ) = Workout(id, context.person, on, title, sets, time, note, Source.MANUAL)

    /** A note does not say what it holds, on purpose. Here it has to. */
    private fun WorkoutDraft.hashed() = "$on $title $sets $time ${note.value}"
}

private fun Exercises.known(): Map<ExerciseId, Exercise> = all().associateBy { it.id }

internal fun Consents.hold(person: ActorId) = (agreedTo(person) ?: 0) >= CONSENT_VERSION

/** Somewhere on earth it is this day already. */
internal fun TimeSource.latestDay(): LocalDate = now().atOffset(ZoneOffset.ofHours(FURTHEST_EAST)).toLocalDate()

private const val FURTHEST_EAST = 14
