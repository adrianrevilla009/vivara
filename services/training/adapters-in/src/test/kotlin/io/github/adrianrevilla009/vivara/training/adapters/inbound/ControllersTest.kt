package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.github.adrianrevilla009.vivara.training.application.Attempt
import io.github.adrianrevilla009.vivara.training.application.GivePrograms
import io.github.adrianrevilla009.vivara.training.application.ImportHealth
import io.github.adrianrevilla009.vivara.training.application.Imported
import io.github.adrianrevilla009.vivara.training.application.KeepBenchmarks
import io.github.adrianrevilla009.vivara.training.application.KeepExercises
import io.github.adrianrevilla009.vivara.training.application.KeepFigures
import io.github.adrianrevilla009.vivara.training.application.KeepPrograms
import io.github.adrianrevilla009.vivara.training.application.KeepWorkouts
import io.github.adrianrevilla009.vivara.training.application.Leaderboard
import io.github.adrianrevilla009.vivara.training.application.LoggedWorkout
import io.github.adrianrevilla009.vivara.training.application.ReadWorkouts
import io.github.adrianrevilla009.vivara.training.application.Refusal
import io.github.adrianrevilla009.vivara.training.application.RunWods
import io.github.adrianrevilla009.vivara.training.application.SessionPlace
import io.github.adrianrevilla009.vivara.training.application.ShowLeaderboards
import io.github.adrianrevilla009.vivara.training.application.WorkoutDraft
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
import io.github.adrianrevilla009.vivara.training.domain.Grams
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Mark
import io.github.adrianrevilla009.vivara.training.domain.Measure
import io.github.adrianrevilla009.vivara.training.domain.Measured
import io.github.adrianrevilla009.vivara.training.domain.Muscle
import io.github.adrianrevilla009.vivara.training.domain.Note
import io.github.adrianrevilla009.vivara.training.domain.Person
import io.github.adrianrevilla009.vivara.training.domain.Place
import io.github.adrianrevilla009.vivara.training.domain.Point
import io.github.adrianrevilla009.vivara.training.domain.Program
import io.github.adrianrevilla009.vivara.training.domain.ProgramId
import io.github.adrianrevilla009.vivara.training.domain.Record
import io.github.adrianrevilla009.vivara.training.domain.Reps
import io.github.adrianrevilla009.vivara.training.domain.ResultId
import io.github.adrianrevilla009.vivara.training.domain.Score
import io.github.adrianrevilla009.vivara.training.domain.Scoring
import io.github.adrianrevilla009.vivara.training.domain.Seconds
import io.github.adrianrevilla009.vivara.training.domain.Session
import io.github.adrianrevilla009.vivara.training.domain.Source
import io.github.adrianrevilla009.vivara.training.domain.Streak
import io.github.adrianrevilla009.vivara.training.domain.Wod
import io.github.adrianrevilla009.vivara.training.domain.WodId
import io.github.adrianrevilla009.vivara.training.domain.Work
import io.github.adrianrevilla009.vivara.training.domain.WorkSet
import io.github.adrianrevilla009.vivara.training.domain.Workout
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.io.InputStream
import java.time.LocalDate
import java.time.ZoneId

@SpringBootTest(classes = [ControllersTest.App::class])
@AutoConfigureMockMvc
@Suppress("LongParameterList") // one per use case
class ControllersTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val exercises: KeepExercises,
        private val keep: KeepWorkouts,
        private val read: ReadWorkouts,
        private val programs: KeepPrograms,
        private val give: GivePrograms,
        private val wods: RunWods,
        private val benchmarks: KeepBenchmarks,
        private val boards: ShowLeaderboards,
        private val figures: KeepFigures,
        private val imports: ImportHealth,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(
            ExerciseController::class,
            WorkoutController::class,
            ProgramController::class,
            WodController::class,
            BenchmarkController::class,
            FigureController::class,
            ImportController::class,
        )
        class App {
            @Bean
            fun exercises() = mockk<KeepExercises>()

            @Bean
            fun keep() = mockk<KeepWorkouts>()

            @Bean
            fun read() = mockk<ReadWorkouts>()

            @Bean
            fun programs() = mockk<KeepPrograms>()

            @Bean
            fun give() = mockk<GivePrograms>()

            @Bean
            fun wods() = mockk<RunWods>()

            @Bean
            fun benchmarks() = mockk<KeepBenchmarks>()

            @Bean
            fun boards() = mockk<ShowLeaderboards>()

            @Bean
            fun figures() = mockk<KeepFigures>()

            @Bean
            fun imports() = mockk<ImportHealth>()
        }

        private val id = UuidV7.generate()
        private val squat = ExerciseId(UuidV7.generate())
        private val me = ActorId.new()
        private val on = LocalDate.parse("2027-01-11")
        private val done = Outcome.success(Unit)

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun label(text: String) = checkNotNull(Label.of(text))

        private fun note(text: String) = checkNotNull(Note.of(text))

        private fun call(
            method: String,
            path: String,
            body: String? = null,
            type: MediaType = MediaType.APPLICATION_JSON,
            person: ActorId = me,
        ): MockHttpServletResponse {
            val call =
                request(HttpMethod.valueOf(method), path)
                    .header("Authorization", "Bearer ${issuer.token("${TenantId.new()}", "$person")}")
                    .header("Idempotency-Key", "a-valid-key")
            body?.let { call.contentType(type).content(it) }
            return mvc.perform(call).andReturn().response
        }

        private fun get(path: String) = call("GET", path).contentAsString

        private fun created(
            path: String,
            body: String,
        ) = call("POST", path, body).let {
            it.status shouldBe 201
            it.contentAsString shouldBe """{"id":"$id"}"""
        }

        @Test
        fun `exercises have names in each language, or the one of the tenant`() {
            val everybodys = ExerciseName.Everybodys(label("Back squat"), label("Sentadilla"))
            val muscles = linkedSetOf(Muscle.LEGS)
            val one = Exercise(squat, everybodys, Measure.WEIGHT, muscles, Equipment.BARBELL)
            val own = Exercise(squat, ExerciseName.Own(label("Rueda")), Measure.WEIGHT, muscles, Equipment.NONE, true)
            every { exercises.all(any()) } returns listOf(one, own)
            every { exercises.add(any(), any(), any()) } answers {
                thirdArg<(ExerciseId) -> Exercise>()(squat) shouldBe own.copy(retired = false)
                Outcome.success(ExerciseId(id))
            }
            every { exercises.retire(any(), squat) } returns done
            every { read.progress(any(), squat) } returns
                Outcome.success(Measure.WEIGHT to listOf(Point(on, 100_000)))

            get("/v1/exercises") shouldBe
                """{"items":[{"id":"$squat","name":null,"names":{"en":"Back squat","es":"Sentadilla"},""" +
                """"measure":"WEIGHT","muscles":["LEGS"],"equipment":"BARBELL","own":false,"retired":false},""" +
                """{"id":"$squat","name":"Rueda","names":null,"measure":"WEIGHT","muscles":["LEGS"],""" +
                """"equipment":"NONE","own":true,"retired":true}]}"""
            created("/v1/exercises", EXERCISE)
            call("DELETE", "/v1/exercises/$squat").status shouldBe 204
            get("/v1/exercises/$squat/progress") shouldBe
                """{"measure":"WEIGHT","items":[{"on":"2027-01-11","value":100000}]}"""
        }

        private val set get() = """{"exerciseId":"$squat","reps":5,"grams":100000,"rpe":8}"""
        private val draft get() =
            """{"on":"2027-01-11","title":"Legs","seconds":3600,"note":"Good","sets":[$set]}"""

        @Test
        fun `a workout is logged, read, changed and deleted`() {
            val written =
                WorkoutDraft(
                    on,
                    label("Legs"),
                    listOf(WorkSet(squat, Reps(5), Grams(100_000), effort = Effort(8))),
                    Seconds(3_600),
                    note("Good"),
                )
            val workout =
                Workout(
                    WorkoutId(id),
                    me,
                    on,
                    written.title,
                    written.sets,
                    written.time,
                    written.note,
                    Source.FIT,
                    Measured(kcal = 300, averageHeartRate = 120),
                )
            val best = Record(Mark(squat, Measure.WEIGHT, 5), 100_000, on, workout.id)
            every { keep.log(any(), any(), written, any()) } returns
                Outcome.success(LoggedWorkout(workout.id, listOf(best)))
            every { read.between(any(), on, on.plusDays(400)) } returns listOf(workout)
            every { read.find(any(), workout.id) } returns Outcome.success(workout)
            every { keep.change(any(), workout.id, written) } returns done
            every { keep.remove(any(), workout.id) } returns done
            every { read.records(any()) } returns listOf(best)
            every { read.streak(any(), on) } returns Streak(3, 1)
            val record =
                """{"exerciseId":"$squat","kind":"WEIGHT","size":5,"value":100000,"on":"2027-01-11",""" +
                    """"workoutId":"$id"}"""
            val body =
                """{"id":"$id","on":"2027-01-11","title":"Legs","seconds":3600,"note":"Good","sets":[""" +
                    """{"exerciseId":"$squat","reps":5,"grams":100000,"seconds":null,"metres":null,"rpe":8}],""" +
                    """"source":"FIT","metres":null,"kcal":300,"averageHeartRate":120}"""

            call("POST", "/v1/workouts", draft).contentAsString shouldBe """{"id":"$id","records":[$record]}"""
            val planned = draft.dropLast(1) + ""","assignmentId":"$id","session":2}"""
            call("POST", "/v1/workouts", planned).status shouldBe 201
            verify { keep.log(any(), any(), written, null) }
            verify { keep.log(any(), any(), written, SessionPlace(AssignmentId(id), 2)) }
            get("/v1/workouts?from=2027-01-11&to=2028-02-15") shouldBe """{"items":[$body]}"""
            get("/v1/workouts/$id") shouldBe body
            call("PUT", "/v1/workouts/$id", draft).status shouldBe 204
            call("DELETE", "/v1/workouts/$id").status shouldBe 204
            get("/v1/records") shouldBe """{"items":[$record]}"""
            get("/v1/streak?today=2027-01-11") shouldBe """{"weeks":3,"thisWeek":1}"""
        }

        private val work get() = """{"exerciseId":"$squat","sets":5,"reps":5}"""
        private val session get() = """{"week":2,"day":1,"title":"Strength","note":"Warm up","work":[$work]}"""
        private val program get() = """{"title":"Twelve weeks","sessions":[$session]}"""

        @Test
        fun `programs are written, given and done`() {
            val sessions =
                listOf(Session(2, 1, label("Strength"), note("Warm up"), listOf(Work(squat, 5, Reps(5)))))
            val one = Program(ProgramId(id), label("Twelve weeks"), sessions)
            val leo = Person(me, label("Leo"))
            val given = Assignment(AssignmentId(id), one.title, leo, on, sessions, setOf(0))
            every { programs.all(any()) } returns Outcome.success(listOf(one))
            every { programs.find(any(), one.id) } returns Outcome.success(one)
            every { programs.add(any(), any(), one.title, sessions) } returns Outcome.success(one.id)
            every { programs.change(any(), one) } returns done
            every { programs.remove(any(), one.id) } returns done
            every { give.give(any(), any(), one.id, leo, on) } returns Outcome.success(given.id)
            every { give.given(any()) } returns Outcome.success(listOf(given))
            every { give.mine(any()) } returns listOf(given)
            every { give.end(any(), given.id) } returns done
            val planned =
                """{"week":2,"day":1,"title":"Strength","note":"Warm up","work":[{"exerciseId":"$squat",""" +
                    """"sets":5,"reps":5,"grams":null,"seconds":null,"metres":null,"rpe":null}]"""

            get("/v1/programs") shouldBe """{"items":[{"id":"$id","title":"Twelve weeks","sessions":1}]}"""
            get("/v1/programs/$id") shouldBe """{"id":"$id","title":"Twelve weeks","sessions":[$planned}]}"""
            created("/v1/programs", program)
            call("PUT", "/v1/programs/$id", program).status shouldBe 204
            call("DELETE", "/v1/programs/$id").status shouldBe 204
            created("/v1/programs/$id/assignments", """{"personId":"$me","name":"Leo","startsOn":"2027-01-11"}""")
            get("/v1/assignments") shouldBe
                """{"items":[{"id":"$id","title":"Twelve weeks","person":{"personId":"$me","name":"Leo"},""" +
                """"startsOn":"2027-01-11","sessions":1,"done":1}]}"""
            get("/v1/me/programs") shouldBe
                """{"items":[{"id":"$id","title":"Twelve weeks","startsOn":"2027-01-11","sessions":[$planned,""" +
                """"on":"2027-01-18","done":true}]}]}"""
            call("DELETE", "/v1/assignments/$id").status shouldBe 204
        }

        @Test
        fun `a workout of the day has results and a leaderboard`() {
            val wod = Wod(WodId(id), on, label("Monday"), note("AMRAP"), Scoring.ROUNDS)
            val mine = ChallengeResult(ResultId(id), me, on, Score(5_012, scaled = true))
            every { wods.between(any(), on, on) } returns listOf(wod to mine, wod to null)
            every { wods.publish(any(), any(), any()) } answers {
                thirdArg<(WodId) -> Wod>()(wod.id) shouldBe wod
                Outcome.success(wod.id)
            }
            every { wods.withdraw(any(), wod.id) } returns done
            every { wods.note(any(), wod.id, mine.score) } returns done
            every { wods.forget(any(), wod.id) } returns done
            val places = listOf(ActorId.new(), me).mapIndexed { i, who -> Place(i + 1, label("Leo"), mine.score, who) }
            every { boards.ofWod(any(), wod.id) } returns Outcome.success(Leaderboard(Scoring.ROUNDS, places))

            val body =
                """{"id":"$id","on":"2027-01-11","title":"Monday","text":"AMRAP","scoring":"ROUNDS","mine":"""
            val score = """"value":5012,"finished":true,"scaled":true"""
            get("/v1/wods?from=2027-01-11&to=2027-01-11") shouldBe
                """{"items":[$body{"id":"$id","on":"2027-01-11",$score,"splits":[]}},${body}null}]}"""
            created("/v1/wods", WOD)
            call("PUT", "/v1/wods/$id/result", """{"value":5012,"scaled":true}""").status shouldBe 204
            call("DELETE", "/v1/wods/$id/result").status shouldBe 204
            get("/v1/wods/$id/leaderboard") shouldBe
                """{"scoring":"ROUNDS","items":[{"rank":1,"name":"Leo",$score,"me":false},""" +
                """{"rank":2,"name":"Leo",$score,"me":true}]}"""
            call("DELETE", "/v1/wods/$id").status shouldBe 204
        }

        @Test
        fun `benchmarks are known by their code`() {
            val attempt = Attempt(on, null, splits = listOf(300, 240))
            every { benchmarks.note(any(), any(), Benchmark.HYROX, attempt) } returns Outcome.success(ResultId(id))
            every { benchmarks.mine(any(), Benchmark.HYROX) } returns
                listOf(ChallengeResult(ResultId(id), me, on, Score(540), attempt.splits))
            every { benchmarks.forget(any(), Benchmark.HYROX, ResultId(id)) } returns done
            every { boards.ofBenchmark(any(), Benchmark.HYROX) } returns Leaderboard(Scoring.TIME, emptyList())

            get("/v1/benchmarks") shouldContain """{"code":"FRAN","scoring":"TIME","segments":[]}"""
            created("/v1/benchmarks/HYROX/results", """{"on":"2027-01-11","splits":[300,240]}""")
            get("/v1/benchmarks/HYROX/results") shouldBe
                """{"items":[{"id":"$id","on":"2027-01-11","value":540,"finished":true,"scaled":false,""" +
                """"splits":[300,240]}]}"""
            get("/v1/benchmarks/HYROX/leaderboard") shouldBe """{"scoring":"TIME","items":[]}"""
            call("DELETE", "/v1/benchmarks/HYROX/results/$id").status shouldBe 204
            call("GET", "/v1/benchmarks/WHAT/results").status shouldBe 404
        }

        @Test
        fun `whoever wants to be seen says under which name`() {
            every { boards.visibleAs(any()) } returnsMany listOf(null, label("Lion")).map { Outcome.success(it) }
            every { boards.change(any(), any(), any()) } returns done

            get(VISIBILITY) shouldBe """{"shown":false,"name":null}"""
            get(VISIBILITY) shouldBe """{"shown":true,"name":"Lion"}"""
            call("PUT", VISIBILITY, """{"shown":true,"name":"Lion"}""").status shouldBe 204
            call("PUT", VISIBILITY, """{"shown":false}""").status shouldBe 204
            verify { boards.change(any(), true, label("Lion")) }
            verify { boards.change(any(), false, null) }
        }

        @Test
        fun `figures are noted for a day`() {
            val weight = Figure(on, FigureKind.WEIGHT, "80.50".toBigDecimal(), Source.MANUAL)
            every { figures.between(any(), weight.kind, on, on) } returns listOf(weight)
            every { figures.note(any(), weight.kind, on, "80.5".toBigDecimal()) } returns done
            every { figures.remove(any(), weight.kind, on) } returns done

            get("/v1/figures?kind=WEIGHT&from=2027-01-11&to=2027-01-11") shouldBe
                """{"items":[{"on":"2027-01-11","value":80.50,"source":"MANUAL"}]}"""
            call("PUT", "/v1/figures/WEIGHT/2027-01-11", """{"value":80.5}""").status shouldBe 204
            call("DELETE", "/v1/figures/WEIGHT/2027-01-11").status shouldBe 204
        }

        @Test
        fun `a person sends one file at a time, and only a few people do together`() {
            fun send(person: ActorId) =
                call("POST", IMPORTS, "<gpx/>", MediaType.APPLICATION_OCTET_STREAM, person).status
            val answers = mutableListOf<Int>()
            every { imports.import(any(), any(), any()) } answers {
                // While this one is read, the same person and somebody else send theirs.
                answers += send((firstArg<RequestContext>().actor as Actor.User).id)
                answers += send(ActorId.new())
                Outcome.success(Imported(Source.GPX, 1, 0, 0))
            }

            repeat(2) {
                send(me) shouldBe 200
                answers shouldContainExactly listOf(429, 429, 429, 503, 200, 200)
                answers.clear()
            }
        }

        @Test
        fun `a file is read as it comes`() {
            every { imports.import(any(), any(), ZoneId.of("Europe/Madrid")) } answers {
                String(secondArg<InputStream>().readAllBytes()) shouldBe "<gpx/>"
                Outcome.success(Imported(Source.GPX, 1, 2, 3))
            }

            val binary = MediaType.APPLICATION_OCTET_STREAM
            call("POST", IMPORTS, "<gpx/>", binary).contentAsString shouldBe
                """{"format":"GPX","workouts":1,"figures":2,"known":3}"""
            call("POST", "/v1/imports?timeZone=Mars", "<gpx/>", binary).status shouldBe 400
        }

        @Test
        fun `a file that does not end is cut off`() {
            fun read(size: Int) = UpTo(3, ByteArray(size).inputStream())
            read(3).readAllBytes().size shouldBe 3
            shouldThrow<PlatformException> { read(4).readAllBytes() }.code.category.httpStatus shouldBe 413
            val one = read(4)
            repeat(3) { one.read() shouldBe 0 }
            shouldThrow<PlatformException> { one.read() }
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = [
                """/v1/exercises | "WEIGHT"               | "LUCK"             | /measure""",
                """/v1/exercises | ["LEGS"]               | []                 | /muscles""",
                """/v1/exercises | ["LEGS"]               | ["TAIL"]           | /muscles/0""",
                """/v1/exercises | "Rueda"                | " "                | /name""",
                """/v1/workouts  | "on":"2027-01-11"      | "on":null          | /on""",
                """/v1/workouts  | "title":"Legs"         | "title":""         | /title""",
                """/v1/workouts  | "seconds":3600         | "seconds":0        | /seconds""",
                """/v1/workouts  | "reps":5               | "reps":0           | /sets/0""",
                """/v1/workouts  | "exerciseId"           | "other"            | /sets/0/exerciseId""",
                """/v1/workouts  | "note":"Good"          | "note":"\u0000"    | /note""",
                """/v1/workouts  | "note":"Good"          | "assignmentId":"ID" | /session""",
                """/v1/programs  | "week":2               | "week":53          | /sessions/0""",
                """/v1/programs  | "sets":5               | "sets":null        | /sessions/0/work/0/sets""",
                """/v1/programs  | "sets":5               | "sets":51          | /sessions/0/work/0""",
                """/v1/wods      | "AMRAP"                | " "                | /text""",
                """/v1/wods      | "ROUNDS"               | "BEAUTY"           | /scoring""",
            ],
        )
        fun `what is wrong is a problem that points at its field`(
            path: String,
            right: String,
            wrong: String,
            pointer: String,
        ) {
            val body =
                when (path) {
                    "/v1/exercises" -> EXERCISE
                    "/v1/workouts" -> draft
                    "/v1/programs" -> program
                    else -> WOD
                }
            body shouldContain right

            val answer = call("POST", path, body.replace(right, wrong.replace("ID", "$id")))

            answer.status shouldBe 422
            answer.contentAsString shouldContain """"pointer":"$pointer""""
        }

        @Test
        fun `too many of something and scores that cannot be are refused`() {
            val sets = List(201) { set }.joinToString(",")
            val none = """{"title":"Twelve weeks","sessions":[]}"""
            mapOf(
                "/v1/workouts" to """{"on":"2027-01-11","title":"Legs","sets":[$sets]}""",
                "/v1/programs" to none,
                "/v1/benchmarks/FRAN/results" to """{"on":"2027-01-11","value":-1}""",
            ).forEach { (path, body) -> call("POST", path, body).status shouldBe 422 }
            call("PUT", "/v1/wods/$id/result", """{"value":-1}""").status shouldBe 422
        }

        @ParameterizedTest
        @CsvSource(
            "/v1/workouts/x",
            "/v1/workouts?from=2027-01-11&to=2027-01-10",
            "/v1/workouts?from=2027-01-11&to=2028-02-16",
            "/v1/workouts?from=2027-01-11",
            "/v1/wods?from=monday&to=2027-01-10",
            "/v1/figures?kind=LUCK&from=2027-01-11&to=2027-01-11",
        )
        fun `an address that names nothing is a bad request`(path: String) {
            call("GET", path).status shouldBe 400
        }

        @ParameterizedTest
        @EnumSource(Refusal::class)
        fun `every refusal has its problem`(refusal: Refusal) {
            every { wods.forget(any(), WodId(id)) } returns Outcome.failure(refusal)

            val answer = call("DELETE", "/v1/wods/$id/result")

            answer.status shouldBe
                when (refusal) {
                    Refusal.NOT_ALLOWED, Refusal.NO_CONSENT -> 403
                    Refusal.NOT_FOUND -> 404
                    Refusal.KEY_REUSED, Refusal.TOO_MANY -> 409
                    else -> 422
                }
            answer.contentType shouldBe "application/problem+json"
        }

        companion object {
            private const val IMPORTS = "/v1/imports?timeZone=Europe/Madrid"
            private const val VISIBILITY = "/v1/me/leaderboards"
            private const val EXERCISE =
                """{"name":"Rueda","measure":"WEIGHT","muscles":["LEGS"],"equipment":"NONE"}"""
            private const val WOD = """{"on":"2027-01-11","title":"Monday","text":"AMRAP","scoring":"ROUNDS"}"""
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                issuer.register { name, value -> registry.add(name, value) }
        }
    }
