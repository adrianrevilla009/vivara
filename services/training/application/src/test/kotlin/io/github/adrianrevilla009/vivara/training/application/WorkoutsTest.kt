package io.github.adrianrevilla009.vivara.training.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.training.domain.AssignmentId
import io.github.adrianrevilla009.vivara.training.domain.Equipment
import io.github.adrianrevilla009.vivara.training.domain.Exercise
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.ExerciseName
import io.github.adrianrevilla009.vivara.training.domain.Grams
import io.github.adrianrevilla009.vivara.training.domain.Measure
import io.github.adrianrevilla009.vivara.training.domain.Metres
import io.github.adrianrevilla009.vivara.training.domain.Muscle
import io.github.adrianrevilla009.vivara.training.domain.Note
import io.github.adrianrevilla009.vivara.training.domain.Program
import io.github.adrianrevilla009.vivara.training.domain.ProgramId
import io.github.adrianrevilla009.vivara.training.domain.Reps
import io.github.adrianrevilla009.vivara.training.domain.Seconds
import io.github.adrianrevilla009.vivara.training.domain.Session
import io.github.adrianrevilla009.vivara.training.domain.Streak
import io.github.adrianrevilla009.vivara.training.domain.WorkSet
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.UUID

class WorkoutsTest {
    private val gym = Gym()
    private val leo = gym.context(gym.leo)
    private val eva = gym.context(gym.eva)

    private fun lifted(
        reps: Int,
        kilograms: Int,
    ) = WorkSet(gym.squat.id, Reps(reps), Grams(kilograms * 1000))

    private fun draft(vararg sets: WorkSet) =
        WorkoutDraft(gym.today, label("Legs"), sets.toList(), Seconds(3600), Note.EMPTY)

    private fun log(
        name: String,
        draft: WorkoutDraft,
        session: SessionPlace? = null,
    ) = gym.keepWorkouts.log(leo, key(name), draft, session)

    private fun Outcome<Refusal, LoggedWorkout>.logged() = checkNotNull(getOrNull())

    @Test
    fun `a workout tells what was better than ever, once, and others do not see it`() {
        val first = log("one", draft(lifted(5, 80))).logged()
        first.records.map { it.mark.size } shouldContainExactly listOf(1, 3, 5)
        log("one", draft(lifted(5, 80))).logged() shouldBe first
        log("two", draft(lifted(5, 70))).logged().records.shouldBeEmpty()
        log("three", draft(lifted(1, 100))).logged().records.map { it.value } shouldContainExactly listOf(100_000L)

        gym.logged shouldHaveSize 3
        gym.best.map { it.workout } shouldHaveSize 2
        gym.readWorkouts.records(leo).associate { it.mark.size to it.value } shouldBe
            mapOf(1 to 100_000L, 3 to 80_000L, 5 to 80_000L)
        gym.readWorkouts.find(eva, first.id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.readWorkouts.records(eva).shouldBeEmpty()
        gym.readWorkouts.between(leo, gym.today, gym.today) shouldHaveSize 3
        gym.readWorkouts.streak(leo, gym.today) shouldBe Streak(1, 1)
    }

    @Test
    fun `without the best workout the next best is the record`() {
        log("one", draft(lifted(1, 80)))
        val second = log("two", draft(lifted(1, 100))).logged().id
        gym.keepWorkouts.change(leo, second, draft(lifted(1, 90))) shouldBe Outcome.success(Unit)
        gym.readWorkouts.records(leo).map { it.value } shouldContainExactly listOf(90_000L)
        gym.keepWorkouts.remove(leo, second) shouldBe Outcome.success(Unit)
        gym.readWorkouts.records(leo).map { it.value } shouldContainExactly listOf(80_000L)
        gym.keepWorkouts.remove(leo, second) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.keepWorkouts.change(leo, second, draft()) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.readWorkouts
            .progress(leo, gym.squat.id)
            .getOrNull()
            ?.second
            ?.map { it.value } shouldBe listOf(80_000L)
        gym.readWorkouts.progress(leo, ExerciseId(UUID.randomUUID())) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `a workout that makes no sense is refused`() {
        val unknown = WorkSet(ExerciseId(UUID.randomUUID()), Reps(1))
        log("one", draft(unknown)) shouldBe Outcome.failure(Refusal.UNKNOWN_EXERCISE)
        log("one", draft(WorkSet(gym.squat.id, Reps(5)))) shouldBe Outcome.failure(Refusal.INCOMPLETE_SET)
        val soon = draft().copy(on = gym.today.plusDays(2))
        log("one", soon) shouldBe Outcome.failure(Refusal.IN_THE_FUTURE)
        gym.follow.consent(gym.leo.id, null, gym.time.now())
        log("one", draft()) shouldBe Outcome.failure(Refusal.NO_CONSENT)
        gym.logged.shouldBeEmpty()
    }

    private val sessions =
        listOf(2, 1).map { Session(it, 1, label("Week $it"), Note.EMPTY, emptyList()) }

    private fun program(): ProgramId =
        checkNotNull(gym.keepPrograms.add(eva, key("program"), label("Base"), sessions).getOrNull())

    private fun give(id: ProgramId) = gym.givePrograms.give(eva, key("give"), id, gym.leo, gym.today)

    @Test
    fun `staff give a program, a person does it, and staff see how far they are`() {
        val id = program()
        program() shouldBe id
        val given = checkNotNull(give(id).getOrNull())
        val changed = Program(id, label("Other"), sessions.take(1))
        gym.keepPrograms.change(eva, changed) shouldBe Outcome.success(Unit)

        gym.givePrograms.mine(leo).map { it.title.value to it.sessions.size } shouldContainExactly listOf("Base" to 2)
        gym.givePrograms.mine(eva).shouldBeEmpty()
        log("one", draft(), SessionPlace(given, 1)).logged()
        log("two", draft(), SessionPlace(given, 2)) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        val stranger = SessionPlace(AssignmentId(UUID.randomUUID()), 0)
        log("two", draft(), stranger) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.givePrograms
            .given(eva)
            .getOrNull()
            ?.single()
            ?.done shouldBe setOf(1)
        gym.looked shouldContainExactly listOf(eva.actor)

        gym.givePrograms.end(gym.context(gym.mia), given) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.givePrograms.end(leo, given) shouldBe Outcome.success(Unit)
        gym.givePrograms.mine(leo).shouldBeEmpty()
    }

    @Test
    fun `whoever leaves has no program any more and gets none`() {
        val id = program()
        give(id)
        gym.follow.member(gym.tenant, gym.leo.id, here = false, gym.time.now())
        gym.givePrograms.mine(leo).shouldBeEmpty()
        gym.givePrograms.give(eva, key("again"), id, gym.leo, gym.today) shouldBe Outcome.failure(Refusal.NOT_A_MEMBER)
        gym.keepPrograms.remove(eva, id) shouldBe Outcome.success(Unit)
        gym.keepPrograms.find(eva, id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.keepPrograms.remove(eva, id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.givePrograms.give(eva, key("again"), id, gym.mia, gym.today) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        val none = Program(id, label("Base"), sessions.take(1))
        gym.keepPrograms.change(eva, none) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `programs and exercises are for staff to change`() {
        val id = program()
        gym.keepPrograms.all(leo) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        gym.keepPrograms.find(leo, id) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        gym.givePrograms.given(leo) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        gym.looked.shouldBeEmpty()
        val mine = Program(id, label("Mine"), sessions.take(1))
        gym.keepPrograms.add(leo, key("mine"), mine.title, mine.sessions) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        gym.keepPrograms.change(leo, mine) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        gym.keepPrograms.remove(leo, id) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        gym.givePrograms.give(leo, key("mine"), id, gym.leo, gym.today) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        gym.keepPrograms
            .find(eva, id)
            .getOrNull()
            ?.title shouldBe label("Base")
        gym.givePrograms.mine(leo).shouldBeEmpty()
        val given = checkNotNull(give(id).getOrNull())
        gym.givePrograms.end(eva, given) shouldBe Outcome.success(Unit)
        gym.givePrograms.mine(leo).shouldBeEmpty()
        gym.keepPrograms
            .all(eva)
            .getOrNull()
            ?.map { it.id } shouldBe listOf(id)

        val bridge: (ExerciseId) -> Exercise = {
            Exercise(it, ExerciseName.Own(label("Bridge")), Measure.REPS, setOf(Muscle.GLUTES), Equipment.NONE)
        }
        gym.keepExercises.add(leo, key("bridge"), bridge) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        val own = checkNotNull(gym.keepExercises.add(eva, key("bridge"), bridge).getOrNull())
        gym.keepExercises.add(eva, key("bridge"), bridge).getOrNull() shouldBe own
        gym.keepExercises.retire(leo, own) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        gym.keepExercises.retire(eva, own) shouldBe Outcome.success(Unit)
        gym.keepExercises.retire(eva, gym.squat.id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.keepExercises
            .all(leo)
            .filter { it.retired }
            .map { it.id } shouldContainExactly listOf(own)
        // Old workouts can still be corrected.
        log("one", draft(WorkSet(own, Reps(20)))).logged().records shouldHaveSize 1
    }

    @Test
    fun `a program names exercises that exist`() {
        val work =
            io.github.adrianrevilla009.vivara.training.domain
                .Work(ExerciseId(UUID.randomUUID()), sets = 3)
        val session = Session(1, 1, label("Legs"), Note.EMPTY, listOf(work))
        gym.keepPrograms.add(eva, key("program"), label("Base"), listOf(session)) shouldBe
            Outcome.failure(Refusal.UNKNOWN_EXERCISE)
        gym.readWorkouts.find(leo, WorkoutId(UUID.randomUUID())) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        val run = WorkSet(gym.run.id, distance = Metres(5000), time = Seconds(1500))
        log("run", draft(run)).logged().records.map { it.value } shouldContainExactly listOf(1500L)
    }
}
