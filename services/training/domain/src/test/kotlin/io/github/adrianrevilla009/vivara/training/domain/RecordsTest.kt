package io.github.adrianrevilla009.vivara.training.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.maps.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID

class RecordsTest {
    private val monday = LocalDate.parse("2026-12-21")
    private val me = ActorId.new()

    private fun exercise(measure: Measure) =
        Exercise(
            ExerciseId(UUID.randomUUID()),
            ExerciseName.Own(checkNotNull(Label.of("Squat"))),
            measure,
            setOf(Muscle.LEGS),
            Equipment.BARBELL,
        )

    private val squat = exercise(Measure.WEIGHT)
    private val pullUp = exercise(Measure.REPS)
    private val plank = exercise(Measure.TIME)
    private val run = exercise(Measure.DISTANCE)
    private val all = listOf(squat, pullUp, plank, run).associateBy { it.id }

    private fun lifted(
        reps: Int,
        kilograms: Int,
    ) = WorkSet(squat.id, Reps(reps), Grams(kilograms * 1000))

    private fun ran(
        metres: Int,
        seconds: Int,
    ) = WorkSet(run.id, distance = Metres(metres), time = Seconds(seconds))

    private fun workout(
        on: LocalDate,
        vararg sets: WorkSet,
    ) = Workout(WorkoutId(UUID.randomUUID()), me, on, checkNotNull(Label.of("Legs")), sets.toList())

    @Test
    fun `eight repetitions are also five, three and one`() {
        squat.marksOf(lifted(8, 60)) shouldContainExactly
            listOf(1, 3, 5).associate { Mark(squat.id, Measure.WEIGHT, it) to 60_000L }
    }

    @Test
    fun `a set without what counts is no record`() {
        squat.marksOf(WorkSet(squat.id, Reps(5))).shouldBeEmpty()
        squat.marksOf(lifted(5, 0)).shouldBeEmpty()
        run.marksOf(WorkSet(run.id, distance = Metres(5000))).shouldBeEmpty()
    }

    @Test
    fun `the best of each mark counts, and the earlier one of two`() {
        val first = workout(monday, lifted(5, 80), WorkSet(pullUp.id, Reps(8)), WorkSet(plank.id, time = Seconds(90)))
        val second = workout(monday.plusDays(2), lifted(5, 80), lifted(1, 100), WorkSet(pullUp.id, Reps(9)))
        recordsOf(listOf(second, first), all)
            .map { Triple(it.mark.measure to it.mark.size, it.value, it.workout) }
            .shouldContainExactly(
                Triple(Measure.WEIGHT to 1, 100_000L, second.id),
                Triple(Measure.WEIGHT to 3, 80_000L, first.id),
                Triple(Measure.WEIGHT to 5, 80_000L, first.id),
                Triple(Measure.REPS to 0, 9L, second.id),
                Triple(Measure.TIME to 0, 90L, first.id),
            )
    }

    @Test
    fun `over a distance the shortest time is the best`() {
        val slow = workout(monday, ran(5000, 1500), ran(1000, 240))
        val fast = workout(monday.plusDays(1), ran(5000, 1440))
        recordsOf(listOf(slow, fast), all).associate { it.mark.size to it.value } shouldBe
            mapOf(5000 to 1440L, 1000 to 240L)
    }

    @Test
    fun `progress is the best of each day`() {
        val first = workout(monday, lifted(5, 80), lifted(1, 90))
        val second = workout(monday.plusDays(2), lifted(3, 90), lifted(20, 60))
        squat.progressIn(listOf(second, first)) shouldContainExactly
            listOf(Point(monday, 93_333), Point(monday.plusDays(2), 99_000))
        run.progressIn(listOf(workout(monday, ran(5000, 1500), ran(400, 100)))) shouldContainExactly
            listOf(Point(monday, 250))
        plank.progressIn(listOf(first)).shouldBeEmpty()
    }

    @Test
    fun `a set has to say what counts`() {
        squat.fits(lifted(5, 80)) shouldBe true
        squat.fits(WorkSet(squat.id, Reps(5))) shouldBe false
        pullUp.fits(WorkSet(pullUp.id, Reps(5))) shouldBe true
        plank.fits(WorkSet(plank.id, Reps(5))) shouldBe false
        run.fits(WorkSet(run.id, distance = Metres(100))) shouldBe true
    }

    @Test
    fun `a week without a workout ends the streak, the one that runs does not`() {
        val days = listOf(-28L, -14, -13, -7).map(monday::plusDays)
        Streak.of(days, monday.plusDays(3)) shouldBe Streak(weeks = 2, thisWeek = 0)
        Streak.of(days + monday, monday.plusDays(3)) shouldBe Streak(weeks = 3, thisWeek = 1)
        Streak.of(days, monday.plusDays(7)) shouldBe Streak(weeks = 0, thisWeek = 0)
        Streak.of(listOf(monday.plusDays(9)), monday) shouldBe Streak(weeks = 0, thisWeek = 0)
    }
}
