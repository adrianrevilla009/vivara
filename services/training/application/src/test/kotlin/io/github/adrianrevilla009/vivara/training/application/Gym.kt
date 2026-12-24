package io.github.adrianrevilla009.vivara.training.application

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.github.adrianrevilla009.vivara.training.domain.Assignment
import io.github.adrianrevilla009.vivara.training.domain.AssignmentId
import io.github.adrianrevilla009.vivara.training.domain.ChallengeResult
import io.github.adrianrevilla009.vivara.training.domain.Equipment
import io.github.adrianrevilla009.vivara.training.domain.Exercise
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.ExerciseName
import io.github.adrianrevilla009.vivara.training.domain.Figure
import io.github.adrianrevilla009.vivara.training.domain.FigureKind
import io.github.adrianrevilla009.vivara.training.domain.FoundWorkout
import io.github.adrianrevilla009.vivara.training.domain.HealthFile
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Measure
import io.github.adrianrevilla009.vivara.training.domain.Muscle
import io.github.adrianrevilla009.vivara.training.domain.Person
import io.github.adrianrevilla009.vivara.training.domain.Program
import io.github.adrianrevilla009.vivara.training.domain.ProgramId
import io.github.adrianrevilla009.vivara.training.domain.Record
import io.github.adrianrevilla009.vivara.training.domain.ResultId
import io.github.adrianrevilla009.vivara.training.domain.Source
import io.github.adrianrevilla009.vivara.training.domain.Wod
import io.github.adrianrevilla009.vivara.training.domain.WodId
import io.github.adrianrevilla009.vivara.training.domain.Workout
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

fun label(text: String) = checkNotNull(Label.of(text))

fun personOf(name: String) = Person(ActorId(UUID.nameUUIDFromBytes(name.toByteArray())), label(name))

fun key(name: String) = IdempotencyKey("key-of-$name")

/** A gym in memory. As in the database, people see their own things only. */
class Gym(
    val time: SteppableTimeSource = SteppableTimeSource(Instant.parse("2026-12-24T09:00:00Z")),
) : Work {
    val tenant = TenantId(UUID(0, 7))
    val today: LocalDate = LocalDate.parse("2026-12-24")
    val eva = personOf("Eva")
    val leo = personOf("Leo")
    val mia = personOf("Mia")
    private val commands = mutableMapOf<String, Outcome<Refusal, String>>()
    private var self = eva.id

    val squat = exercise("Squat", Measure.WEIGHT)
    val run = exercise("Run", Measure.DISTANCE)
    val exercises = InMemoryExercises(mutableListOf(squat, run))
    val workouts = InMemoryWorkouts { self }
    val assignments = InMemoryAssignments()
    val programs = InMemoryPrograms()
    val wods = InMemoryWods()
    val visibility = InMemoryVisibility { self }
    val consents = InMemoryConsents(listOf(eva, leo, mia).associateTo(mutableMapOf()) { it.id to (1 to Instant.EPOCH) })
    val members = InMemoryMembers()
    val results = InMemoryResults(this) { self }
    val figures = InMemoryFigures { self }
    val logged = mutableListOf<WorkoutId>()
    val best = mutableListOf<Record>()
    var file: HealthFile? = null

    private val log =
        CommandLog { _, key, fingerprint, command ->
            val name = "${key.value} ${fingerprint.value}"
            commands[name] ?: command().also { if (it is Outcome.Success) commands[name] = it }
        }
    private val events =
        object : TrainingEvents {
            override fun logged(
                tenant: TenantId,
                workout: Workout,
                at: Instant,
            ) {
                logged += workout.id
            }

            override fun best(
                tenant: TenantId,
                person: ActorId,
                record: Record,
                at: Instant,
            ) {
                best += record
            }
        }
    val looked = mutableListOf<Actor>()
    private val trail = Trail { _, reader -> looked += reader }

    /** What happens while a file is read, which can take minutes. */
    var whileReading: () -> Unit = {}
    private val files =
        HealthFiles { _, _ ->
            whileReading()
            file ?: throw UnreadableFile("Nothing")
        }

    val keepExercises = KeepExercises(this, log, exercises, time)
    val keepWorkouts = KeepWorkouts(this, log, workouts, exercises, assignments, consents, events, time)
    val readWorkouts = ReadWorkouts(this, workouts, exercises)
    val keepPrograms = KeepPrograms(this, log, programs, exercises, time)
    val givePrograms = GivePrograms(this, log, programs, assignments, members, trail, time)
    val runWods = RunWods(this, log, wods, results, consents, time)
    val benchmarks = KeepBenchmarks(this, log, results, consents, time)
    val leaderboards = ShowLeaderboards(this, wods, results, visibility, consents)
    val keepFigures = KeepFigures(this, figures, consents, time)
    val imports = ImportHealth(this, files, workouts, figures, consents, events, time)
    val follow = FollowPeople(this, consents, members, assignments, visibility)

    /** Eva is staff. */
    fun context(person: Person) =
        RequestContext(tenant, Actor.User(person.id), if (person == eva) setOf(TRAINING_MANAGE) else emptySet())

    private fun exercise(
        name: String,
        measure: Measure,
    ) = Exercise(
        ExerciseId(UUID.nameUUIDFromBytes(name.toByteArray())),
        ExerciseName.Everybodys(label(name), label(name)),
        measure,
        setOf(Muscle.LEGS),
        Equipment.NONE,
    )

    override fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T {
        self = person
        return work()
    }

    override fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T {
        self = person
        return work()
    }
}

class InMemoryExercises(
    private val kept: MutableList<Exercise>,
) : Exercises {
    override fun all() = kept.toList()

    override fun add(exercise: Exercise) {
        kept += exercise
    }

    override fun retire(id: ExerciseId): Boolean {
        val at = kept.indexOfFirst { it.id == id && it.isOwn }
        if (at >= 0) kept[at] = kept[at].copy(retired = true)
        return at >= 0
    }
}

class InMemoryWorkouts(
    private val self: () -> ActorId,
) : Workouts,
    FoundWorkouts {
    private val kept = linkedMapOf<WorkoutId, Workout>()
    private val began = mutableListOf<Pair<ActorId, Instant>>()

    private fun mine() = kept.values.filter { it.person == self() }

    override fun between(
        from: LocalDate,
        to: LocalDate,
        limit: Int,
    ) = mine().filter { it.on in from..to }.sortedByDescending { it.on }.take(limit)

    override fun having(exercises: Set<ExerciseId>) =
        mine().filter { workout -> workout.sets.any { it.exercise in exercises } }

    override fun days() = mine().map { it.on }.distinct()

    override fun find(id: WorkoutId) = mine().find { it.id == id }

    override fun save(workout: Workout) {
        kept[workout.id] = workout
    }

    override fun remove(id: WorkoutId) = find(id) != null && kept.remove(id) != null

    override fun lock(person: ActorId) = Unit

    override fun starts(
        from: Instant,
        to: Instant,
    ) = began.filter { it.first == self() && it.second in from..to }.map { it.second }

    override fun add(
        workout: Workout,
        found: FoundWorkout,
    ) {
        save(workout)
        began += workout.person to found.startedAt
    }
}

class InMemoryPrograms : Programs {
    private val kept = linkedMapOf<ProgramId, Program>()

    override fun all() = kept.values.toList()

    override fun find(id: ProgramId) = kept[id]

    override fun save(program: Program) {
        kept[program.id] = program
    }

    override fun remove(id: ProgramId) = kept.remove(id) != null
}

class InMemoryAssignments : Assignments {
    private val kept = linkedMapOf<AssignmentId, Assignment>()

    override fun all() = kept.values.toList()

    override fun of(person: ActorId) = all().filter { it.person.id == person }

    override fun find(id: AssignmentId) = kept[id]

    override fun add(assignment: Assignment) {
        kept[assignment.id] = assignment
    }

    override fun remove(id: AssignmentId) {
        kept -= id
    }

    override fun tick(
        id: AssignmentId,
        place: Int,
        workout: WorkoutId,
    ) {
        kept.computeIfPresent(id) { _, one -> one.copy(done = one.done + place) }
    }
}

class InMemoryWods : Wods {
    private val kept = linkedMapOf<WodId, Wod>()

    override fun between(
        from: LocalDate,
        to: LocalDate,
    ) = kept.values.filter { it.on in from..to }

    override fun find(id: WodId) = kept[id]

    override fun add(wod: Wod) {
        kept[wod.id] = wod
    }

    override fun remove(id: WodId) = kept.remove(id) != null
}

class InMemoryResults(
    private val gym: Gym,
    private val self: () -> ActorId,
) : Results {
    private val kept = mutableListOf<Pair<Challenge, ChallengeResult>>()

    override fun mine(challenge: Challenge) =
        kept
            .filter {
                it.first == challenge && it.second.person == self()
            }.map { it.second }
            .sortedByDescending { it.on }

    override fun add(
        challenge: Challenge,
        result: ChallengeResult,
    ) {
        kept += challenge to result
    }

    override fun remove(
        challenge: Challenge,
        id: ResultId,
    ) = kept.removeAll { it.first == challenge && it.second.id == id && it.second.person == self() }

    override fun shown(challenge: Challenge) =
        kept.filter { it.first == challenge }.mapNotNull { (_, result) ->
            gym.visibility.names[result.person]
                ?.takeIf { gym.consents.agreedTo(result.person) != null && !gym.members.hasLeft(result.person) }
                ?.let { Person(result.person, it) to result.score }
        }
}

class InMemoryVisibility(
    private val self: () -> ActorId,
) : Visibility {
    val names = mutableMapOf<ActorId, Label>()

    override fun mine() = names[self()]

    override fun change(
        person: ActorId,
        name: Label?,
    ) {
        if (name == null) names -= person else names[person] = name
    }
}

class InMemoryFigures(
    private val self: () -> ActorId,
) : Figures {
    private val kept = mutableMapOf<Triple<ActorId, FigureKind, LocalDate>, Figure>()

    override fun between(
        kind: FigureKind,
        from: LocalDate,
        to: LocalDate,
    ) = kept.filterKeys { it.first == self() && it.second == kind && it.third in from..to }.values.sortedBy { it.on }

    override fun note(
        person: ActorId,
        figure: Figure,
    ) {
        kept[Triple(person, figure.kind, figure.on)] = figure
    }

    override fun remove(
        kind: FigureKind,
        on: LocalDate,
    ) = kept.remove(Triple(self(), kind, on)) != null

    override fun merge(
        person: ActorId,
        figures: List<Figure>,
    ) = figures.count { figure ->
        val known = kept[Triple(person, figure.kind, figure.on)]
        val isNews = known == null || (known.source != Source.MANUAL && known.value != figure.value)
        if (isNews) note(person, figure)
        isNews
    }
}

class InMemoryConsents(
    private val kept: MutableMap<ActorId, Pair<Int?, Instant>>,
) : Consents {
    override fun agreedTo(person: ActorId) = kept[person]?.first

    override fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    ): Boolean {
        val isNews = kept[person]?.let { it.second <= at } ?: true
        if (isNews) kept[person] = version to at
        return isNews
    }
}

class InMemoryMembers : Members {
    private val kept = mutableMapOf<ActorId, Pair<Boolean, Instant>>()

    override fun note(
        person: ActorId,
        here: Boolean,
        at: Instant,
    ): Boolean {
        val isNews = kept[person]?.let { it.second <= at } ?: true
        if (isNews) kept[person] = here to at
        return isNews
    }

    override fun hasLeft(person: ActorId) = kept[person]?.first == false
}
