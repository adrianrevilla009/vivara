package io.github.adrianrevilla009.vivara.training.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class ChallengeTest {
    private fun label(text: String) = checkNotNull(Label.of(text))

    private val ana = Person(ActorId.new(), label("Ana"))
    private val eva = Person(ActorId.new(), label("Eva"))
    private val leo = Person(ActorId.new(), label("Leo"))
    private val mia = Person(ActorId.new(), label("Mia"))

    @Test
    fun `the fastest is first, then who did not finish, then who made it easier`() {
        val places =
            Scoring.TIME.rank(
                listOf(
                    leo to Score(200, scaled = true),
                    ana to Score(90, finished = false),
                    mia to Score(80, finished = false),
                    eva to Score(300),
                    eva to Score(290),
                ),
            )
        places.map { Triple(it.rank, it.name.value, it.score.value) } shouldContainExactly
            listOf(Triple(1, "Eva", 290L), Triple(2, "Ana", 90L), Triple(3, "Mia", 80L), Triple(4, "Leo", 200L))
    }

    @Test
    fun `more rounds are better, and equal ones share a rank`() {
        val places = Scoring.ROUNDS.rank(listOf(leo to Score(18_005), ana to Score(20_000), eva to Score(18_005)))
        places.map { it.rank to it.name.value } shouldContainExactly listOf(1 to "Ana", 2 to "Eva", 2 to "Leo")
    }

    @Test
    fun `a race is the sum of its parts`() {
        val parts = Benchmark.HYROX.segments
        parts shouldHaveSize 17
        Benchmark.HYROX.totalOf(List(17) { 100 }) shouldBe 1700L
        Benchmark.HYROX.totalOf(List(16) { 100 }) shouldBe null
        Benchmark.HYROX.totalOf(List(17) { 0 }) shouldBe null
        Benchmark.HYROX.totalOf(List(16) { 100 } + -1) shouldBe null
        Benchmark.FRAN.totalOf(emptyList()) shouldBe null
        shouldThrow<IllegalArgumentException> { Score(-1) }
    }

    @Test
    fun `figures are rounded and stay within what a body can be`() {
        FigureKind.WEIGHT.value(BigDecimal("70.456")) shouldBe BigDecimal("70.46")
        FigureKind.WEIGHT.value(BigDecimal("7045")) shouldBe null
        FigureKind.STEPS.value(BigDecimal("10432.6")) shouldBe BigDecimal("10433")
        FigureKind.STEPS.value(BigDecimal("-1")) shouldBe null
        // Written out it has a hundred million digits.
        FigureKind.STEPS.value(BigDecimal("1e100000000")) shouldBe null
    }

    @Test
    fun `the same workout out of two files is one`() {
        fun at(time: String) =
            FoundWorkout(
                Instant.parse("2026-12-21T${time}Z"),
                LocalDate.parse("2026-12-21"),
                label("Run"),
                Seconds(1800),
                Measured(),
            )
        val known = listOf(Instant.parse("2026-12-21T07:00:00Z"))
        listOf(at("18:00:30"), at("18:00:00"), at("07:01:59"), at("07:02:01")).unlike(known) shouldContainExactly
            listOf(at("07:02:01"), at("18:00:00"))
    }

    @Test
    fun `sessions fall on the days after the start`() {
        fun session(
            week: Int,
            day: Int,
        ) = Session(week, day, label("Legs"), Note.EMPTY, emptyList())
        val start = LocalDate.parse("2026-12-24")
        session(1, 1).on(start) shouldBe start
        session(2, 3).on(start) shouldBe LocalDate.parse("2027-01-02")
        val sessions = listOf(session(2, 1), session(1, 3), session(1, 1))
        Program.inOrder(sessions).map { it.week to it.day } shouldContainExactly listOf(1 to 1, 1 to 3, 2 to 1)
        shouldThrow<IllegalArgumentException> { Program(ProgramId(UUID.randomUUID()), label("Base"), sessions) }
        shouldThrow<IllegalArgumentException> { session(0, 1) }
        shouldThrow<IllegalArgumentException> { session(1, 8) }
    }

    @Test
    fun `texts and amounts have limits`() {
        Label.of(" ") shouldBe null
        Label.of("a\nb") shouldBe null
        Note.of("a\nb")?.value shouldBe "a\nb"
        Note.of("a".repeat(2001)) shouldBe null
        checkNotNull(Note.of("knee hurts")).toString() shouldBe "Note(10)"
        shouldThrow<IllegalArgumentException> { Reps(0) }
        shouldThrow<IllegalArgumentException> { Grams(-1) }
        shouldThrow<IllegalArgumentException> { Metres(0) }
        shouldThrow<IllegalArgumentException> { Seconds(172_801) }
        shouldThrow<IllegalArgumentException> { Effort(11) }
        shouldThrow<IllegalArgumentException> { Measured(averageHeartRate = 5) }
        shouldThrow<IllegalArgumentException> { Measured(kcal = -5) }
    }

    @Test
    fun `ids are read as they are written`() {
        val id = "0195d3a0-0000-7000-8000-000000000001"
        listOf(
            ExerciseId.parse(id),
            WorkoutId.parse(id),
            ProgramId.parse(id),
            AssignmentId.parse(id),
            WodId.parse(id),
            ResultId.parse(id),
        ).map { "$it" }.distinct() shouldBe listOf(id)
        shouldThrow<IllegalArgumentException> { WodId.parse("1") }
    }

    @Test
    fun `everybody's exercises are not those of a tenant`() {
        val name = ExerciseName.Everybodys(label("Squat"), label("Sentadilla"))
        val id = ExerciseId(UUID.randomUUID())
        val squat = Exercise(id, name, Measure.WEIGHT, setOf(Muscle.LEGS), Equipment.BARBELL)
        squat.isOwn shouldBe false
        squat.copy(name = ExerciseName.Own(label("Squat"))).isOwn shouldBe true
        val work = Work(id, sets = 3, reps = Reps(5))
        shouldThrow<IllegalArgumentException> { work.copy(sets = 0) }
        val session = Session(1, 1, label("Legs"), Note.EMPTY, listOf(work))
        val start = LocalDate.parse("2026-12-24")
        Assignment(AssignmentId(UUID.randomUUID()), label("Base"), ana, start, listOf(session)).done shouldBe emptySet()
    }
}
