package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.Analyses
import io.github.adrianrevilla009.vivara.photoanalysis.application.AnalysisEvents
import io.github.adrianrevilla009.vivara.photoanalysis.application.CommandLog
import io.github.adrianrevilla009.vivara.photoanalysis.application.Consents
import io.github.adrianrevilla009.vivara.photoanalysis.application.Jobs
import io.github.adrianrevilla009.vivara.photoanalysis.application.Photo
import io.github.adrianrevilla009.vivara.photoanalysis.application.Plans
import io.github.adrianrevilla009.vivara.photoanalysis.application.Refusal
import io.github.adrianrevilla009.vivara.photoanalysis.application.UsageBook
import io.github.adrianrevilla009.vivara.photoanalysis.application.Waiting
import io.github.adrianrevilla009.vivara.photoanalysis.application.Work
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Analysis
import io.github.adrianrevilla009.vivara.photoanalysis.domain.AnalysisId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Confidence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Correction
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Eaten
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Effort
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Failure
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodName
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Grams
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Language
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Plan
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Sentence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.State
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Usage
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Verdict
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Optional
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

@SpringBootTest(
    classes = [StoresTest.App::class],
    properties = [
        "spring.flyway.locations=classpath:db/platform,classpath:db/migration",
        "spring.main.web-application-type=none",
        "vivara.model.provider=ollama",
        "vivara.model.url=http://localhost:1",
        "vivara.model.name=none",
        "vivara.model.patience=PT1S",
        "vivara.model.claude.api-key=",
        "vivara.model.claude.dollars-per-million-in=1",
        "vivara.model.claude.dollars-per-million-out=1",
    ],
)
@Suppress("LongParameterList") // one per port under test
class StoresTest
    @Autowired
    constructor(
        private val work: Work,
        private val log: CommandLog,
        private val analyses: Analyses,
        private val jobs: Jobs,
        private val usage: UsageBook,
        private val plans: Plans,
        private val consents: Consents,
        private val events: AnalysisEvents,
        private val jdbc: JdbcTemplate,
    ) {
        @EnableAutoConfiguration
        @ComponentScan
        class App

        private val gym = TenantId.new()
        private val ana = ActorId.new()
        private val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
        private val egg = Candidate(FoodName.of("Huevo")!!, Grams(60), Confidence(90))
        private val reading = Reading("model", "food-photo/v1", listOf(egg), Effort(1_234, 700, 40, Micros(56)))

        private fun analysis(
            person: ActorId = ana,
            at: Instant = now,
            fingerprint: String = "f",
        ) = Analysis(
            AnalysisId(UuidV7.generate()),
            person,
            Kind.SENTENCE,
            Language.SPANISH,
            Sentence.of("un huevo"),
            AnalysisId(UuidV7.generate()),
            fingerprint,
            at,
        )

        private fun <T : Any> mine(
            tenant: TenantId = gym,
            person: ActorId = ana,
            work: () -> T,
        ) = this.work.run(tenant, person, work)

        private fun find(
            id: AnalysisId,
            tenant: TenantId = gym,
            person: ActorId = ana,
        ) = mine(tenant, person) { Optional.ofNullable(analyses.find(id)) }.orElse(null)

        private fun add(
            analysis: Analysis,
            photo: Photo? = null,
        ) = analysis.also {
            mine(person = it.person) {
                analyses.add(it)
                jobs.add(it.id, photo, it.askedAt)
            }
        }

        private fun rows(table: String) =
            work.run(gym, ana) { jdbc.queryForObject("SELECT count(*) FROM $table", Int::class.java)!! }

        @Test
        fun `an analysis comes back as it was, in every state`() {
            val asked = add(analysis())
            find(asked.id) shouldBe asked
            val failed = asked.copy(state = State.Failed(Failure.BUDGET, now))
            val eaten =
                listOf(
                    Eaten(0, FoodName.of("Pavo")!!, Grams(5), FoodId(UUID.randomUUID())),
                    Eaten(null, egg.name, egg.grams, null),
                )
            val read = asked.copy(state = State.Read(reading, now))
            listOf(failed, read).forEach {
                mine { analyses.save(it) }
                find(asked.id) shouldBe it
            }
            val verdict = Verdict(eaten, now)
            mine { analyses.judge(asked.id, verdict) } shouldBe true
            mine { analyses.judge(asked.id, Verdict(emptyList(), now)) } shouldBe false
            find(asked.id) shouldBe read.copy(verdict = verdict)
            mine { analyses.remove(asked.id) }
            find(asked.id) shouldBe null
        }

        @Test
        fun `nobody else sees it, not even in the same tenant`() {
            val asked = add(analysis())

            find(asked.id, person = ActorId.new()) shouldBe null
            find(asked.id, tenant = TenantId.new()) shouldBe null
            mine(person = ActorId.new()) { analyses.remove(asked.id) }
            find(asked.id) shouldBe asked
        }

        @Test
        fun `the newest answer to the same question is found`() {
            fun answered() = mine { Optional.ofNullable(analyses.answered("f")) }.orElse(null)
            add(analysis())
            answered() shouldBe null
            add(analysis().copy(state = State.Read(reading, now)))
            add(analysis().copy(state = State.Read(reading.copy(model = "older"), now.minusSeconds(5))))

            answered()?.state shouldBe State.Read(reading, now)
            mine(person = ActorId.new()) { Optional.ofNullable(analyses.answered("f")) }.isEmpty shouldBe true
        }

        @Test
        fun `a job is taken by one, has its photo and goes with it`() {
            val asked = add(analysis(), Photo(byteArrayOf(1, 2, 3)))
            val until = now.plusSeconds(60)
            jobs.due(now, 1_000) shouldContain Waiting(gym, ana, asked.id)
            jobs.due(now.minusMillis(1), 1_000) shouldNotContain Waiting(gym, ana, asked.id)

            fun claim(at: Instant) =
                mine { Optional.ofNullable(jobs.claim(asked.id, at, at.plusSeconds(60))) }.orElse(null)
            val claims =
                Executors.newFixedThreadPool(4).use { pool ->
                    pool.invokeAll(List(4) { Callable { claim(now) ?: 0 } }).map { it.get() }
                }
            claims.sorted() shouldContainExactly listOf(0, 0, 0, 1)
            claim(until) shouldBe 2
            mine { jobs.postpone(asked.id, now) }
            jobs.due(now, 1_000) shouldContain Waiting(gym, ana, asked.id)
            mine { jobs.photoOf(asked.id)!!.jpeg.toList() } shouldBe listOf<Byte>(1, 2, 3)

            mine { jobs.remove(asked.id) }
            rows("photo") shouldBe 0
            find(asked.id) shouldBe asked
        }

        @Test
        fun `who leaves takes everything along, in every tenant`() {
            val other = TenantId.new()
            val bea = add(analysis(ActorId.new()))
            add(analysis(), Photo(byteArrayOf(1)))
            val elsewhere = analysis()
            mine(other) { analyses.add(elsewhere) }

            work.asPerson(ana) { analyses.removeAll() }

            listOf("analysis", "job", "photo").map(::rows) shouldBe listOf(0, 0, 0)
            find(elsewhere.id, other) shouldBe null
            find(bea.id, person = bea.person) shouldBe bea
        }

        @Test
        fun `an old no takes only what was asked before it`() {
            val old = add(analysis(at = now.minusSeconds(60)))
            val young = add(analysis())

            work.asPerson(ana) { analyses.removeAll(now.minusSeconds(30)) }

            find(old.id) shouldBe null
            find(young.id) shouldBe young
        }

        @Test
        fun `nothing is kept beside a withdrawal`() {
            work.asPerson(ana) { consents.record(ana, 1, now) }
            Executors.newFixedThreadPool(2).use { pool ->
                val hasRead = CountDownLatch(1)
                val asked = analysis()
                val asking =
                    pool.submit {
                        mine {
                            consents.agreedTo() shouldBe 1
                            hasRead.countDown()
                            Thread.sleep(HESITATION)
                            analyses.add(asked)
                        }
                    }
                hasRead.await()
                work.asPerson(ana) {
                    consents.record(ana, null, now.plusSeconds(1))
                    analyses.removeAll()
                }
                asking.get()
                find(asked.id) shouldBe null
            }
        }

        @Test
        fun `after ninety days analyses go`() {
            val old = add(analysis(at = now.minus(Duration.ofDays(91))))
            val young = add(analysis(at = now.minus(Duration.ofDays(89))))

            jobs.forgetOld() shouldBe 1

            find(old.id) shouldBe null
            find(young.id) shouldBe young
        }

        @Test
        fun `two at once cannot both take the last one`() {
            val day = LocalDate.of(2026, 12, 31)
            val people = List(8) { ActorId.new() }

            fun take(person: ActorId) =
                mine(person = person) {
                    (usage.open(person, day).tenantThisMonth < 3).also { if (it) usage.count(person, day, 1) }
                }
            Executors
                .newFixedThreadPool(8)
                .use { pool -> pool.invokeAll(people.map { Callable { take(it) } }).count { it.get() } } shouldBe 3

            mine { usage.open(ana, day.plusDays(1)) } shouldBe Usage(0, 0)
            mine { usage.count(ana, day, 2) }
            mine { usage.count(ana, day, -1) }
            mine { usage.open(ana, day) } shouldBe Usage(1, 4)
            mine { usage.look(ana, day) } shouldBe Usage(1, 4)
            mine { usage.look(ana, day.plusMonths(1)) } shouldBe Usage(0, 0)
        }

        @Test
        fun `money is counted for all tenants together`() {
            val month = YearMonth.of(2030, 1)
            listOf(gym, gym, TenantId.new()).forEach { mine(it) { usage.spend(month, Micros(5)) } }

            usage.spentIn(month) shouldBe Micros(15)
            usage.spentIn(month.plusMonths(1)) shouldBe Micros.NOTHING
        }

        @Test
        fun `the newest plan and the newest answer count`() {
            fun plan() = mine { Optional.ofNullable(plans.current()) }.orElse(null)
            plan() shouldBe null
            work.run(gym) { plans.record(Plan.GROWTH, now) }
            work.run(gym) { plans.record(Plan.STARTER, now.minusSeconds(1)) }
            plan() shouldBe Plan.GROWTH

            fun agreed(tenant: TenantId) = mine(tenant) { Optional.ofNullable(consents.agreedTo()) }.orElse(null)

            fun answer(
                version: Int?,
                at: Instant,
            ) = work.asPerson(ana) { consents.record(ana, version, at) }
            agreed(gym) shouldBe null
            answer(2, now) shouldBe true
            answer(null, now.minusSeconds(1)) shouldBe false
            listOf(gym, TenantId.new()).map(::agreed) shouldBe listOf(2, 2)
            answer(null, now.plusSeconds(1)) shouldBe true
            agreed(gym) shouldBe null
        }

        @Test
        fun `a command that was refused may be tried again, a done one is not repeated`() {
            val print = Fingerprint.of(Actor.User(ana), "ask", "f")

            fun once(
                fingerprint: Fingerprint,
                answer: Outcome<Refusal, String>,
            ) = mine { log.once(gym, IdempotencyKey("attempt-1"), fingerprint) { answer } }
            once(print, Outcome.failure(Refusal.SPENT_TODAY)) shouldBe Outcome.failure(Refusal.SPENT_TODAY)
            once(print, Outcome.success("1")) shouldBe Outcome.success("1")
            once(print, Outcome.success("2")) shouldBe Outcome.success("1")
            once(Fingerprint.of(Actor.User(ana), "ask", "g"), Outcome.success("3")) shouldBe
                Outcome.failure(Refusal.KEY_REUSED)
        }

        @Test
        fun `what others hear is numbers`() {
            // The outbox deletes a row at once, so a trigger keeps what passed through.
            jdbc.execute(
                """
                CREATE TABLE passed (key text, type text, payload bytea);
                CREATE FUNCTION keep() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
                  INSERT INTO passed VALUES (NEW.aggregateid, NEW.type, NEW.payload); RETURN NEW; END $$;
                CREATE TRIGGER keep BEFORE INSERT ON outbox FOR EACH ROW EXECUTE FUNCTION keep();
                """.trimIndent(),
            )
            val id = AnalysisId(UuidV7.generate())
            mine {
                events.analyzed(gym, id, Kind.PHOTO, reading, now)
                events.corrected(gym, id, reading, Correction(1, 2, 3, 4, 5), now)
            }

            val sent =
                jdbc
                    .queryForList("SELECT * FROM passed WHERE key = '$id'")
                    .map { it["type"] to it["payload"] as ByteArray }
            sent.map { it.first } shouldContainExactly listOf("FoodAnalyzed", "AnalysisCorrected")
            AvroEventCodec.load("events/food-analyzed/v1").decode(sent[0].second).run {
                listOf("candidates", "millis", "tokensIn", "tokensOut", "costMicros").map { "${get(it)}" }
            } shouldBe listOf("1", "1234", "700", "40", "56")
            AvroEventCodec.load("events/analysis-corrected/v1").decode(sent[1].second).run {
                listOf("right", "changed", "wrong", "missed", "gramsOff").map { get(it) }
            } shouldBe listOf(1, 2, 3, 4, 5)
        }

        companion object {
            private const val HESITATION = 300L

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
