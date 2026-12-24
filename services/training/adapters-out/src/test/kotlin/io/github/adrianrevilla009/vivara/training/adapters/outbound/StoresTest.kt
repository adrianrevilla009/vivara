package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.training.application.Assignments
import io.github.adrianrevilla009.vivara.training.application.Challenge
import io.github.adrianrevilla009.vivara.training.application.CommandLog
import io.github.adrianrevilla009.vivara.training.application.Consents
import io.github.adrianrevilla009.vivara.training.application.Exercises
import io.github.adrianrevilla009.vivara.training.application.Figures
import io.github.adrianrevilla009.vivara.training.application.FoundWorkouts
import io.github.adrianrevilla009.vivara.training.application.Members
import io.github.adrianrevilla009.vivara.training.application.Programs
import io.github.adrianrevilla009.vivara.training.application.Refusal
import io.github.adrianrevilla009.vivara.training.application.Results
import io.github.adrianrevilla009.vivara.training.application.Visibility
import io.github.adrianrevilla009.vivara.training.application.Wods
import io.github.adrianrevilla009.vivara.training.application.Work
import io.github.adrianrevilla009.vivara.training.application.Workouts
import io.github.adrianrevilla009.vivara.training.domain.Assignment
import io.github.adrianrevilla009.vivara.training.domain.AssignmentId
import io.github.adrianrevilla009.vivara.training.domain.Benchmark
import io.github.adrianrevilla009.vivara.training.domain.ChallengeResult
import io.github.adrianrevilla009.vivara.training.domain.Effort
import io.github.adrianrevilla009.vivara.training.domain.Equipment
import io.github.adrianrevilla009.vivara.training.domain.Exercise
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.ExerciseName
import io.github.adrianrevilla009.vivara.training.domain.Figure
import io.github.adrianrevilla009.vivara.training.domain.FigureKind
import io.github.adrianrevilla009.vivara.training.domain.FoundWorkout
import io.github.adrianrevilla009.vivara.training.domain.Grams
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Measure
import io.github.adrianrevilla009.vivara.training.domain.Measured
import io.github.adrianrevilla009.vivara.training.domain.Metres
import io.github.adrianrevilla009.vivara.training.domain.Muscle
import io.github.adrianrevilla009.vivara.training.domain.Note
import io.github.adrianrevilla009.vivara.training.domain.Person
import io.github.adrianrevilla009.vivara.training.domain.Program
import io.github.adrianrevilla009.vivara.training.domain.ProgramId
import io.github.adrianrevilla009.vivara.training.domain.Reps
import io.github.adrianrevilla009.vivara.training.domain.ResultId
import io.github.adrianrevilla009.vivara.training.domain.Score
import io.github.adrianrevilla009.vivara.training.domain.Scoring
import io.github.adrianrevilla009.vivara.training.domain.Seconds
import io.github.adrianrevilla009.vivara.training.domain.Session
import io.github.adrianrevilla009.vivara.training.domain.Source
import io.github.adrianrevilla009.vivara.training.domain.Wod
import io.github.adrianrevilla009.vivara.training.domain.WodId
import io.github.adrianrevilla009.vivara.training.domain.WorkSet
import io.github.adrianrevilla009.vivara.training.domain.Workout
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldBeIn
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.Optional
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import io.github.adrianrevilla009.vivara.training.domain.Work as PlannedWork

@SpringBootTest(
    classes = [StoresTest.App::class],
    properties = [
        "spring.flyway.locations=classpath:db/platform,classpath:db/migration",
        "spring.main.web-application-type=none",
    ],
)
@Suppress("LongParameterList") // one per port under test
class StoresTest
    @Autowired
    constructor(
        private val work: Work,
        private val log: CommandLog,
        private val exercises: Exercises,
        private val workouts: Workouts,
        private val found: FoundWorkouts,
        private val programs: Programs,
        private val assignments: Assignments,
        private val wods: Wods,
        private val results: Results,
        private val visibility: Visibility,
        private val figures: Figures,
        private val consents: Consents,
        private val members: Members,
        private val jdbc: JdbcClient,
    ) {
        @EnableAutoConfiguration
        @ComponentScan
        class App {
            @Bean
            fun time() = TimeSource.system()
        }

        private val ids = UuidV7(TimeSource.system())
        private val gym = TenantId.new()
        private val leo = person("Leo")
        private val ana = person("Ana")
        private val monday = LocalDate.parse("2027-01-11")
        private val now = Instant.parse("2027-01-11T09:00:00Z")
        private val squat = ExerciseId.parse("00000000-0000-4000-a000-000000000001")
        private val run = ExerciseId.parse("00000000-0000-4000-a000-000000000059")

        private fun person(name: String) = Person(ActorId.new(), label(name))

        private fun label(text: String) = checkNotNull(Label.of(text))

        private fun note(text: String) = checkNotNull(Note.of(text))

        private fun <T : Any> `as`(
            person: Person,
            tenant: TenantId = gym,
            work: () -> T,
        ) = this.work.run(tenant, person.id, work)

        private fun <T : Any> maybe(
            person: Person,
            tenant: TenantId = gym,
            work: () -> T?,
        ): T? = `as`(person, tenant) { Optional.ofNullable(work()) }.orElse(null)

        private fun workout(
            on: LocalDate = monday,
            person: Person = leo,
        ) = Workout(
            WorkoutId(ids.next()),
            person.id,
            on,
            label("Piernas"),
            listOf(
                WorkSet(squat, Reps(5), Grams(100_000), effort = Effort(8)),
                WorkSet(run, time = Seconds(300), distance = Metres(1000)),
            ),
            Seconds(3600),
            note("Bien\ny más"),
        )

        private fun kept(workout: Workout) = workout.also { `as`(leo) { workouts.save(it) } }

        private fun agree(
            person: Person,
            version: Int? = 1,
            at: Instant = now,
        ) = work.asPerson(person.id) { consents.record(person.id, version, at) }

        @Test
        fun `everybody's exercises are there, and a tenant adds its own`() {
            val known = `as`(leo) { exercises.all() }
            known.count { !it.isOwn } shouldBe EVERYBODYS
            known.first { it.id == squat }.let { listOf(it.name, it.measure, it.muscles, it.equipment) } shouldBe
                listOf(
                    ExerciseName.Everybodys(label("Back squat"), label("Sentadilla trasera")),
                    Measure.WEIGHT,
                    setOf(Muscle.LEGS, Muscle.GLUTES),
                    Equipment.BARBELL,
                )

            val own =
                Exercise(
                    ExerciseId(ids.next()),
                    ExerciseName.Own(label("Rueda")),
                    Measure.REPS,
                    setOf(Muscle.CORE),
                    Equipment.NONE,
                )
            `as`(ana) { exercises.add(own) }
            `as`(leo) { exercises.all() }.filter { it.isOwn } shouldContainExactly listOf(own)
            `as`(leo, TenantId.new()) { exercises.all() }.none { it.isOwn } shouldBe true

            `as`(ana) { exercises.retire(own.id) } shouldBe true
            `as`(ana) { exercises.all() }.single { it.isOwn } shouldBe own.copy(retired = true)
            // Those of everybody belong to no tenant.
            `as`(ana) { exercises.retire(squat) } shouldBe false
        }

        @Test
        fun `a workout comes back as it was, for its person in its tenant only`() {
            val one = kept(workout())
            maybe(leo) { workouts.find(one.id) } shouldBe one
            maybe(ana) { workouts.find(one.id) } shouldBe null
            maybe(leo, TenantId.new()) { workouts.find(one.id) } shouldBe null

            val changed = one.copy(title = label("Otro"), sets = one.sets.take(1), time = null)
            kept(changed)
            maybe(leo) { workouts.find(one.id) } shouldBe changed

            `as`(ana) { workouts.remove(one.id) } shouldBe false
            shouldThrow<DataAccessException> { `as`(ana) { workouts.save(one) } }
            `as`(leo) { workouts.remove(one.id) } shouldBe true
            maybe(leo) { workouts.find(one.id) } shouldBe null
        }

        @Test
        fun `workouts are found by day and by exercise`() {
            val first = kept(workout())
            val second = kept(workout(monday.plusDays(1)).copy(sets = emptyList()))
            val third = kept(workout(monday.plusDays(1)))

            fun between(
                from: LocalDate,
                limit: Int,
            ) = `as`(leo) { workouts.between(from, monday.plusDays(1), limit) }
            between(monday, 2) shouldContainExactly listOf(third, second)
            between(monday, 9) shouldContainExactly listOf(third, second, first)
            between(monday.plusDays(1), 9) shouldContainExactly listOf(third, second)
            `as`(leo) { workouts.having(setOf(run)) } shouldContainExactly listOf(first, third)
            `as`(leo) { workouts.having(emptySet()) }.shouldBeEmpty()
            `as`(leo) { workouts.days() } shouldContainExactlyInAnyOrder listOf(monday, monday.plusDays(1))
        }

        @Test
        fun `a workout out of a file says when it began`() {
            val measured = Measured(Metres(5_000), 320, 150)
            val run = FoundWorkout(now, monday, label("Running"), Seconds(1_500), measured)
            val one = workout().copy(sets = emptyList(), source = Source.FIT, measured = measured)
            `as`(leo) {
                this.found.lock(leo.id)
                this.found.add(one, run)
            }

            maybe(leo) { workouts.find(one.id) } shouldBe one
            `as`(leo) { found.starts(now, now) } shouldContainExactly listOf(now)
            `as`(leo) { found.starts(now.plusSeconds(1), now.plusSeconds(9)) }.shouldBeEmpty()
            `as`(ana) { found.starts(now, now) }.shouldBeEmpty()
        }

        @Test
        fun `a program comes back as it was, and what a person got does not change with it`() {
            val session =
                Session(1, 1, label("Fuerza"), note("Calienta"), listOf(PlannedWork(squat, 5, Reps(5), Grams(80_000))))
            val program = Program(ProgramId(ids.next()), label("Doce semanas"), listOf(session))
            val given =
                Assignment(AssignmentId(ids.next()), program.title, leo, monday, program.sessions)
            `as`(ana) {
                programs.save(program)
                assignments.add(given)
                programs.save(program.copy(title = label("Otro")))
            }

            maybe(ana) { programs.find(program.id) }?.title shouldBe label("Otro")
            `as`(ana, TenantId.new()) { programs.all() }.shouldBeEmpty()
            `as`(ana, TenantId.new()) { assignments.all() }.shouldBeEmpty()

            val done = kept(workout())
            repeat(2) { `as`(leo) { assignments.tick(given.id, 0, done.id) } }
            // Staff see it only while the person agrees.
            `as`(ana) { assignments.all() } shouldContainExactly listOf(given)
            agree(leo)
            `as`(ana) { assignments.all() } shouldContainExactly listOf(given.copy(done = setOf(0)))
            agree(leo, null, now.plusSeconds(1))
            `as`(ana) { assignments.all() } shouldContainExactly listOf(given)
            `as`(leo) { assignments.all() } shouldContainExactly listOf(given.copy(done = setOf(0)))
            `as`(ana) { assignments.of(ana.id) }.shouldBeEmpty()

            // Without the workout the session is not done.
            `as`(leo) { workouts.remove(done.id) }
            maybe(leo) { assignments.find(given.id) } shouldBe given
            `as`(ana) { programs.remove(program.id) } shouldBe true
            `as`(leo) { assignments.of(leo.id) } shouldContainExactly listOf(given)
            `as`(ana) { assignments.remove(given.id) }
            `as`(ana) { assignments.all() }.shouldBeEmpty()
        }

        private fun wod() = Wod(WodId(ids.next()), monday, label("Lunes"), note("AMRAP 12"), Scoring.ROUNDS)

        private fun result(
            person: Person,
            value: Long,
            splits: List<Int> = emptyList(),
        ) = ChallengeResult(ResultId(ids.next()), person.id, monday, Score(value, false, true), splits)

        @Test
        fun `a result belongs to its person, and is seen by others only while they want it`() {
            val wod = wod()
            val today = Challenge.OfTheDay(wod.id)
            `as`(ana) { wods.add(wod) }
            `as`(leo) { wods.between(monday, monday) } shouldContainExactly listOf(wod)
            maybe(leo, TenantId.new()) { wods.find(wod.id) } shouldBe null
            val mine = result(leo, 5_012)
            `as`(leo) { results.add(today, mine) }

            fun shown() = `as`(ana) { results.shown(today) }
            `as`(leo) { results.mine(today) } shouldContainExactly listOf(mine)
            `as`(ana) { results.mine(today) }.shouldBeEmpty()
            shown().shouldBeEmpty()

            agree(leo)
            `as`(leo) { visibility.change(leo.id, label("El León")) }
            shown() shouldContainExactly listOf(Person(leo.id, label("El León")) to mine.score)
            `as`(ana) { results.mine(today) }.shouldBeEmpty()
            `as`(ana) { results.remove(today, mine.id) } shouldBe false
            `as`(ana, TenantId.new()) { results.shown(today) }.shouldBeEmpty()

            // Whoever takes the consent back is gone at once.
            agree(leo, null, now.plusSeconds(1))
            shown().shouldBeEmpty()
            agree(leo, 1, now.plusSeconds(2))
            shown().size shouldBe 1

            `as`(ana) { members.note(leo.id, false, now) }
            shown().shouldBeEmpty()
            `as`(ana) { members.note(leo.id, true, now.plusSeconds(1)) }
            shown().size shouldBe 1

            maybe(leo) { visibility.mine() } shouldBe label("El León")
            maybe(ana) { visibility.mine() } shouldBe null
            `as`(leo) { visibility.change(leo.id, null) }
            shown().shouldBeEmpty()

            `as`(ana) { wods.remove(wod.id) } shouldBe true
            `as`(leo) { results.mine(today) }.shouldBeEmpty()
        }

        /** Without any condition: what the policies alone let through. */
        private fun rows(
            table: String,
            person: Person,
            tenant: TenantId = gym,
        ) = `as`(person, tenant) { jdbc.sql("SELECT count(*) FROM $table").query(Int::class.java).single() }

        @Test
        fun `the database itself hides what is of others`() {
            kept(workout())
            `as`(leo) {
                figures.note(leo.id, Figure(monday, FigureKind.WEIGHT, BigDecimal("80.00"), Source.MANUAL))
                results.add(Challenge.Known(Benchmark.FRAN), result(leo, 300))
            }
            listOf("workout", "work_set", "figure", "result").forEach {
                (rows(it, leo) > 0) shouldBe true
                rows(it, ana) shouldBe 0
                rows(it, leo, TenantId.new()) shouldBe 0
            }

            agree(leo)
            rows("result", ana) shouldBe 0
            `as`(leo) { visibility.change(leo.id, leo.name) }
            rows("result", ana) shouldBe 1
            rows("result", ana, TenantId.new()) shouldBe 0
            `as`(ana) { members.note(leo.id, false, now) }
            rows("result", ana) shouldBe 0
            `as`(ana) { members.note(leo.id, true, now) }
            rows("result", ana) shouldBe 1
            agree(leo, null, now.plusSeconds(1))
            rows("result", ana) shouldBe 0

            // Taking the consent back reaches every tenant.
            work.asPerson(leo.id) { visibility.change(leo.id, null) }
            maybe(leo) { visibility.mine() } shouldBe null
        }

        @Test
        fun `a result that two requests write at once is there once`() {
            val wod = wod()
            val today = Challenge.OfTheDay(wod.id)
            `as`(ana) { wods.add(wod) }
            val both = List(2) { result(leo, 100L + it) }
            Executors.newFixedThreadPool(2).use { pool ->
                val start = CountDownLatch(1)
                val done =
                    both.map {
                        pool.submit {
                            start.await()
                            `as`(leo) { results.add(today, it) }
                        }
                    }
                start.countDown()
                done.forEach { it.get() }
            }
            `as`(leo) { results.mine(today) }.single().score.value shouldBeIn listOf(100L, 101L)
        }

        @Test
        fun `nobody shows somebody else`() {
            shouldThrow<DataAccessException> { `as`(ana) { visibility.change(leo.id, label("Leo")) } }
            val hyrox = Challenge.Known(Benchmark.HYROX)
            shouldThrow<DataAccessException> { `as`(ana) { results.add(hyrox, result(leo, 1)) } }
        }

        @Test
        fun `a benchmark keeps every result with its splits`() {
            val hyrox = Challenge.Known(Benchmark.HYROX)
            val (first, second) =
                List(2) {
                    result(leo, 4_000L + it, List(17) { place -> place + it }).copy(on = monday.plusDays(it.toLong()))
                }
            `as`(leo) { listOf(first, second).forEach { results.add(hyrox, it) } }

            `as`(leo) { results.mine(hyrox) } shouldContainExactly listOf(second, first)
            `as`(leo) { results.mine(Challenge.Known(Benchmark.FRAN)) }.shouldBeEmpty()
            `as`(leo) { results.remove(hyrox, first.id) } shouldBe true
            `as`(leo) { results.mine(hyrox) } shouldContainExactly listOf(second)
        }

        private fun weight(
            on: LocalDate,
            value: String,
            source: Source = Source.APPLE_HEALTH,
        ) = Figure(on, FigureKind.WEIGHT, BigDecimal(value), source)

        @Test
        fun `figures out of a file never replace those noted by hand`() {
            val byHand = weight(monday, "80.50", Source.MANUAL)
            val tuesday = monday.plusDays(1)
            `as`(leo) { figures.note(leo.id, byHand) }

            fun merge(vararg found: Figure) = `as`(leo) { figures.merge(leo.id, found.toList()) }
            merge(weight(monday, "81.00"), weight(tuesday, "80.00")) shouldBe 1
            merge(weight(monday, "81.00"), weight(tuesday, "80.00")) shouldBe 0
            merge(weight(tuesday, "79.90")) shouldBe 1

            fun all(person: Person) = `as`(person) { figures.between(FigureKind.WEIGHT, monday, tuesday) }
            all(leo) shouldContainExactly listOf(byHand, weight(tuesday, "79.90"))
            all(ana).shouldBeEmpty()
            `as`(leo) { figures.between(FigureKind.STEPS, monday, tuesday) }.shouldBeEmpty()
            `as`(leo) { figures.note(leo.id, weight(tuesday, "79.00", Source.MANUAL)) }
            all(leo).last() shouldBe weight(tuesday, "79.00", Source.MANUAL)
            `as`(ana) { figures.remove(FigureKind.WEIGHT, monday) } shouldBe false
            `as`(leo) { figures.remove(FigureKind.WEIGHT, monday) } shouldBe true
        }

        @Test
        fun `the newest answer about health data counts in every tenant`() {
            fun agreed(tenant: TenantId = gym) = maybe(ana, tenant) { consents.agreedTo(leo.id) }
            agreed() shouldBe null
            agree(leo, 2)
            agree(leo, null, now.minusSeconds(1))
            listOf(agreed(), agreed(TenantId.new())) shouldBe listOf(2, 2)
            agree(leo, null, now.plusSeconds(1))
            agreed() shouldBe null
            // Nobody but the person whose answer it is, and not from inside a tenant.
            shouldThrow<DataAccessException> { `as`(ana) { consents.record(leo.id, 2, now.plusSeconds(9)) } }
        }

        @Test
        fun `the newest word about a member counts`() {
            fun left() = `as`(ana) { members.hasLeft(leo.id) }

            fun note(
                here: Boolean,
                at: Instant,
            ) = `as`(ana) { members.note(leo.id, here, at) }
            left() shouldBe false
            note(false, now) shouldBe true
            note(true, now.minusSeconds(1)) shouldBe false
            left() shouldBe true
            `as`(ana, TenantId.new()) { members.hasLeft(leo.id) } shouldBe false
        }

        @Test
        fun `a command that was refused may be tried again, a done one is not repeated`() {
            val key = IdempotencyKey("a-valid-key")

            fun once(
                person: Person,
                result: Outcome<Refusal, String>,
            ) = `as`(person) { log.once(gym, key, Fingerprint.of(Actor.User(person.id), "log")) { result } }
            once(leo, Outcome.failure(Refusal.NOT_FOUND)) shouldBe Outcome.failure(Refusal.NOT_FOUND)
            once(leo, Outcome.success("1")) shouldBe Outcome.success("1")
            once(leo, Outcome.success("2")) shouldBe Outcome.success("1")
            once(ana, Outcome.success("3")) shouldBe Outcome.failure(Refusal.KEY_REUSED)
        }

        companion object {
            private const val EVERYBODYS = 65

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
