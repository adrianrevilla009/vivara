package io.github.adrianrevilla009.vivara.training.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.training.domain.Benchmark
import io.github.adrianrevilla009.vivara.training.domain.Figure
import io.github.adrianrevilla009.vivara.training.domain.FigureKind
import io.github.adrianrevilla009.vivara.training.domain.FoundWorkout
import io.github.adrianrevilla009.vivara.training.domain.HealthFile
import io.github.adrianrevilla009.vivara.training.domain.Measured
import io.github.adrianrevilla009.vivara.training.domain.Note
import io.github.adrianrevilla009.vivara.training.domain.Person
import io.github.adrianrevilla009.vivara.training.domain.Score
import io.github.adrianrevilla009.vivara.training.domain.Scoring
import io.github.adrianrevilla009.vivara.training.domain.Seconds
import io.github.adrianrevilla009.vivara.training.domain.Source
import io.github.adrianrevilla009.vivara.training.domain.Wod
import io.github.adrianrevilla009.vivara.training.domain.WodId
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.InputStream
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class ChallengesAndFiguresTest {
    private val gym = Gym()
    private val leo = gym.context(gym.leo)
    private val eva = gym.context(gym.eva)
    private val mia = gym.context(gym.mia)

    private fun wod(name: String = "wod"): WodId {
        val text = checkNotNull(Note.of("5 rounds"))
        val published =
            gym.runWods.publish(eva, key(name)) { Wod(it, gym.today, label("Thursday"), text, Scoring.TIME) }
        return checkNotNull(published.getOrNull())
    }

    private fun show(person: Person) =
        gym.leaderboards.change(gym.context(person), shown = true, person.name) shouldBe Outcome.success(Unit)

    private fun names(id: WodId) =
        gym.leaderboards
            .ofWod(eva, id)
            .getOrNull()
            ?.places
            ?.map { it.name.value }

    @Test
    fun `only who chose to be seen is on a leaderboard, and hiding works at once`() {
        val id = wod()
        gym.runWods.note(leo, id, Score(300)) shouldBe Outcome.success(Unit)
        gym.runWods.note(leo, id, Score(290)) shouldBe Outcome.success(Unit)
        gym.runWods.note(mia, id, Score(280)) shouldBe Outcome.success(Unit)
        names(id) shouldBe emptyList()
        show(gym.leo)
        names(id) shouldBe listOf("Leo")
        show(gym.mia)
        names(id) shouldBe listOf("Mia", "Leo")
        gym.leaderboards.visibleAs(leo).getOrNull() shouldBe gym.leo.name
        gym.leaderboards.change(leo, shown = false, null) shouldBe Outcome.success(Unit)
        names(id) shouldBe listOf("Mia")
        gym.follow.member(gym.tenant, gym.mia.id, here = false, gym.time.now())
        names(id) shouldBe emptyList()
        gym.leaderboards.ofWod(eva, WodId(UUID.randomUUID())) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `without the consent nothing is written or shown, but one can hide`() {
        val id = wod()
        gym.runWods.note(leo, id, Score(300))
        show(gym.leo)
        gym.follow.consent(gym.leo.id, null, gym.time.now())
        names(id) shouldBe emptyList()
        val no = Outcome.failure(Refusal.NO_CONSENT)
        gym.runWods.note(leo, id, Score(200)) shouldBe no
        gym.benchmarks.note(leo, key("fran"), Benchmark.FRAN, Attempt(gym.today, 200)) shouldBe no
        gym.keepFigures.note(leo, FigureKind.WEIGHT, gym.today, BigDecimal(80)) shouldBe no
        gym.imports.import(leo, InputStream.nullInputStream(), ZoneOffset.UTC) shouldBe no
        gym.leaderboards.change(leo, shown = true, gym.leo.name) shouldBe no
        gym.leaderboards.change(leo, shown = false, null) shouldBe Outcome.success(Unit)
        gym.runWods
            .between(leo, gym.today, gym.today)
            .single()
            .second
            ?.score shouldBe Score(300)
    }

    @Test
    fun `whoever agrees again or comes back chooses again to be seen`() {
        val id = wod()
        gym.runWods.note(leo, id, Score(300))
        show(gym.leo)
        val at = gym.time.now()
        gym.follow.consent(gym.leo.id, null, at)
        gym.follow.consent(gym.leo.id, 1, at.plusSeconds(1))
        names(id) shouldBe emptyList()
        show(gym.leo)
        // An old word that comes late changes nothing.
        gym.follow.consent(gym.leo.id, null, at)
        names(id) shouldBe listOf("Leo")
        gym.follow.member(gym.tenant, gym.leo.id, here = false, at)
        gym.follow.member(gym.tenant, gym.leo.id, here = true, at.plusSeconds(1))
        names(id) shouldBe emptyList()
    }

    @Test
    fun `staff publish and withdraw, people note and forget`() {
        val id = wod()
        wod() shouldBe id
        val none: (WodId) -> Wod = { Wod(it, gym.today, label("Mine"), Note.EMPTY, Scoring.REPS) }
        gym.runWods.publish(leo, key("mine"), none) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        gym.runWods.forget(leo, id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.runWods.note(leo, id, Score(300))
        gym.runWods.forget(leo, id) shouldBe Outcome.success(Unit)
        gym.runWods.withdraw(leo, id) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        gym.runWods.withdraw(eva, id) shouldBe Outcome.success(Unit)
        gym.runWods.withdraw(eva, id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.runWods.note(leo, id, Score(300)) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        repeat(RunWods.MOST_OF_A_DAY) { wod("wod-$it") }
        gym.runWods.publish(eva, key("another"), none) shouldBe Outcome.failure(Refusal.TOO_MANY)
        gym.leaderboards.change(leo, shown = true, null) shouldBe Outcome.failure(Refusal.NO_NAME)
    }

    @Test
    fun `a race is noted with its parts`() {
        val splits = List(Benchmark.HYROX.segments.size) { 240 }

        fun note(
            name: String,
            attempt: Attempt,
            benchmark: Benchmark = Benchmark.HYROX,
        ) = gym.benchmarks.note(leo, key(name), benchmark, attempt)

        val id = checkNotNull(note("race", Attempt(gym.today, null, splits = splits)).getOrNull())
        note("race", Attempt(gym.today, null, splits = splits)).getOrNull() shouldBe id
        note("short", Attempt(gym.today, null, splits = splits.drop(1))) shouldBe Outcome.failure(Refusal.WRONG_SCORE)
        note("none", Attempt(gym.today, null)) shouldBe Outcome.failure(Refusal.WRONG_SCORE)
        val soon = Attempt(gym.today.plusDays(3), 100)
        note("soon", soon, Benchmark.FRAN) shouldBe Outcome.failure(Refusal.IN_THE_FUTURE)
        gym.benchmarks
            .mine(leo, Benchmark.HYROX)
            .single()
            .score shouldBe Score(4080)
        show(gym.leo)
        gym.leaderboards
            .ofBenchmark(mia, Benchmark.HYROX)
            .places
            .map { it.rank } shouldContainExactly listOf(1)
        gym.benchmarks.forget(mia, Benchmark.HYROX, id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.benchmarks.forget(leo, Benchmark.HYROX, id) shouldBe Outcome.success(Unit)
    }

    private val run =
        FoundWorkout(
            Instant.parse("2026-12-23T17:00:00Z"),
            gym.today.minusDays(1),
            label("Run"),
            Seconds(1800),
            Measured(averageHeartRate = 150),
        )

    private fun steps(value: Int) = Figure(gym.today, FigureKind.STEPS, BigDecimal(value), Source.APPLE_HEALTH)

    private fun import(file: HealthFile?): Outcome<Refusal, Imported> {
        gym.file = file
        return gym.imports.import(leo, InputStream.nullInputStream(), ZoneOffset.UTC)
    }

    @Test
    fun `the same file twice, or a newer one, adds nothing twice`() {
        val file = HealthFile(Source.APPLE_HEALTH, listOf(run), listOf(steps(4000)))
        import(file).getOrNull() shouldBe Imported(Source.APPLE_HEALTH, workouts = 1, figures = 1, known = 0)
        import(file).getOrNull() shouldBe Imported(Source.APPLE_HEALTH, workouts = 0, figures = 0, known = 2)
        val later = run.copy(startedAt = run.startedAt.plusSeconds(7200))
        val newer = HealthFile(Source.APPLE_HEALTH, listOf(run, later), listOf(steps(9000)))
        import(newer).getOrNull() shouldBe Imported(Source.APPLE_HEALTH, workouts = 1, figures = 1, known = 1)
        val watch = HealthFile(Source.FIT, listOf(run.copy(startedAt = run.startedAt.plusSeconds(40))), emptyList())
        import(watch).getOrNull() shouldBe Imported(Source.FIT, workouts = 0, figures = 0, known = 1)
        gym.readWorkouts.between(leo, gym.today.minusDays(1), gym.today) shouldHaveSize 2
        gym.logged shouldHaveSize 2
        gym.readWorkouts.between(mia, gym.today.minusDays(1), gym.today).shouldBeEmpty()
        import(null) shouldBe Outcome.failure(Refusal.UNREADABLE_FILE)
    }

    @Test
    fun `whoever takes the consent back while the file is read keeps nothing of it`() {
        gym.whileReading = { gym.follow.consent(gym.leo.id, null, gym.time.now()) }
        import(HealthFile(Source.APPLE_HEALTH, listOf(run), listOf(steps(4000)))) shouldBe
            Outcome.failure(Refusal.NO_CONSENT)
        gym.readWorkouts.between(leo, gym.today.minusDays(1), gym.today).shouldBeEmpty()
        gym.keepFigures.between(leo, FigureKind.STEPS, gym.today, gym.today).shouldBeEmpty()
    }

    @Test
    fun `what was noted by hand stays`() {
        gym.keepFigures.note(leo, FigureKind.STEPS, gym.today, BigDecimal(5000)) shouldBe Outcome.success(Unit)
        import(HealthFile(Source.APPLE_HEALTH, emptyList(), listOf(steps(4000)))).getOrNull()?.figures shouldBe 0
        gym.keepFigures.between(leo, FigureKind.STEPS, gym.today, gym.today).map { it.value } shouldContainExactly
            listOf(BigDecimal(5000))
        gym.keepFigures.remove(leo, FigureKind.STEPS, gym.today) shouldBe Outcome.success(Unit)
        gym.keepFigures.remove(leo, FigureKind.STEPS, gym.today) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        gym.keepFigures.note(leo, FigureKind.WEIGHT, gym.today, BigDecimal(1)) shouldBe
            Outcome.failure(Refusal.WRONG_FIGURE)
        gym.keepFigures.note(leo, FigureKind.WEIGHT, gym.today.plusDays(3), BigDecimal(80)) shouldBe
            Outcome.failure(Refusal.IN_THE_FUTURE)
    }
}
