package io.github.adrianrevilla009.vivara.training.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.training.domain.Assignment
import io.github.adrianrevilla009.vivara.training.domain.AssignmentId
import io.github.adrianrevilla009.vivara.training.domain.Benchmark
import io.github.adrianrevilla009.vivara.training.domain.ChallengeResult
import io.github.adrianrevilla009.vivara.training.domain.Exercise
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.Figure
import io.github.adrianrevilla009.vivara.training.domain.FigureKind
import io.github.adrianrevilla009.vivara.training.domain.FoundWorkout
import io.github.adrianrevilla009.vivara.training.domain.HealthFile
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Person
import io.github.adrianrevilla009.vivara.training.domain.Program
import io.github.adrianrevilla009.vivara.training.domain.ProgramId
import io.github.adrianrevilla009.vivara.training.domain.Record
import io.github.adrianrevilla009.vivara.training.domain.ResultId
import io.github.adrianrevilla009.vivara.training.domain.Score
import io.github.adrianrevilla009.vivara.training.domain.Wod
import io.github.adrianrevilla009.vivara.training.domain.WodId
import io.github.adrianrevilla009.vivara.training.domain.Workout
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Runs work in one transaction. Never read a file inside. */
interface Work {
    /** Sees the tenant, and of what people did only what [person] may see. */
    fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T

    /** Sees what belongs to [person] whatever the tenant. */
    fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T
}

/** Runs a command once per key, unless it refuses; call it inside [Work]. */
fun interface CommandLog {
    fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String>
}

interface Exercises {
    /** Everybody's and those of the tenant, retired ones too. */
    fun all(): List<Exercise>

    fun add(exercise: Exercise)

    /** False when the tenant has none like this. */
    fun retire(id: ExerciseId): Boolean
}

/** Workouts of the person in the transaction. */
interface Workouts {
    /** The latest first, at most [limit]. */
    fun between(
        from: LocalDate,
        to: LocalDate,
        limit: Int,
    ): List<Workout>

    /** Whole workouts in which one of [exercises] was done. */
    fun having(exercises: Set<ExerciseId>): List<Workout>

    /** The days with a workout, once for each. */
    fun days(): List<LocalDate>

    fun find(id: WorkoutId): Workout?

    /** Adds or replaces it. */
    fun save(workout: Workout)

    fun remove(id: WorkoutId): Boolean
}

/** Workouts out of files, of the person in the transaction. */
interface FoundWorkouts {
    /** Makes another import of this person wait until the transaction ends. */
    fun lock(person: ActorId)

    /** When those out of files began. */
    fun starts(
        from: Instant,
        to: Instant,
    ): List<Instant>

    fun add(
        workout: Workout,
        found: FoundWorkout,
    )
}

interface Programs {
    fun all(): List<Program>

    fun find(id: ProgramId): Program?

    /** Adds or replaces it. */
    fun save(program: Program)

    fun remove(id: ProgramId): Boolean
}

/** Programs that people have and that did not end. */
interface Assignments {
    fun all(): List<Assignment>

    fun of(person: ActorId): List<Assignment>

    fun find(id: AssignmentId): Assignment?

    fun add(assignment: Assignment)

    fun remove(id: AssignmentId)

    /** The session at [place] was done with this workout. */
    fun tick(
        id: AssignmentId,
        place: Int,
        workout: WorkoutId,
    )
}

interface Wods {
    fun between(
        from: LocalDate,
        to: LocalDate,
    ): List<Wod>

    fun find(id: WodId): Wod?

    fun add(wod: Wod)

    fun remove(id: WodId): Boolean
}

/** What a result is about. */
sealed interface Challenge {
    data class OfTheDay(
        val id: WodId,
    ) : Challenge

    data class Known(
        val benchmark: Benchmark,
    ) : Challenge
}

interface Results {
    /** Of the person in the transaction, the latest first. */
    fun mine(challenge: Challenge): List<ChallengeResult>

    fun add(
        challenge: Challenge,
        result: ChallengeResult,
    )

    fun remove(
        challenge: Challenge,
        id: ResultId,
    ): Boolean

    /** Only of people who chose to be seen, still agree to it and are still here. The store holds this by itself. */
    fun shown(challenge: Challenge): List<Pair<Person, Score>>
}

/** Null as a name means that nobody else sees the results. */
interface Visibility {
    fun mine(): Label?

    fun change(
        person: ActorId,
        name: Label?,
    )
}

/** Figures of the person in the transaction. */
interface Figures {
    fun between(
        kind: FigureKind,
        from: LocalDate,
        to: LocalDate,
    ): List<Figure>

    fun note(
        person: ActorId,
        figure: Figure,
    )

    fun remove(
        kind: FigureKind,
        on: LocalDate,
    ): Boolean

    /** Adds what is new and changes what differs, but never what was noted by hand. Says how many that were. */
    fun merge(
        person: ActorId,
        figures: List<Figure>,
    ): Int
}

/** Whether people agreed that we keep data about their health. */
interface Consents {
    /** The version of the text [person] agreed to. The answer holds until the transaction ends. */
    fun agreedTo(person: ActorId): Int?

    /** Takes null for a no; false, without a change, when something newer is known. */
    fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    ): Boolean
}

/** What the tenant service said about who is here. */
interface Members {
    /** Keeps the newest word about a person; false when a newer one is known already. */
    fun note(
        person: ActorId,
        here: Boolean,
        at: Instant,
    ): Boolean

    /** False also for somebody nobody told us about, because their event may still come. */
    fun hasLeft(person: ActorId): Boolean
}

/** Tells the audit log which staff looked how far people are; never what it says. */
fun interface Trail {
    fun sawAssignments(
        tenant: TenantId,
        reader: Actor,
    )
}

interface TrainingEvents {
    fun logged(
        tenant: TenantId,
        workout: Workout,
        at: Instant,
    )

    fun best(
        tenant: TenantId,
        person: ActorId,
        record: Record,
        at: Instant,
    )
}

/** Not a kind of file we know, or a broken one. */
class UnreadableFile(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

fun interface HealthFiles {
    /** Reads it to the end without keeping it. [zone] is for files that know no zone. Throws [UnreadableFile]. */
    fun read(
        content: InputStream,
        zone: ZoneId,
    ): HealthFile
}
