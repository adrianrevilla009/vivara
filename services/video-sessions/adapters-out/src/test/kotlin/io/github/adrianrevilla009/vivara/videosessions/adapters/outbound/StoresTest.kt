package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.videosessions.application.Appointments
import io.github.adrianrevilla009.vivara.videosessions.application.CommandLog
import io.github.adrianrevilla009.vivara.videosessions.application.Consents
import io.github.adrianrevilla009.vivara.videosessions.application.Members
import io.github.adrianrevilla009.vivara.videosessions.application.Notes
import io.github.adrianrevilla009.vivara.videosessions.application.Offers
import io.github.adrianrevilla009.vivara.videosessions.application.Refusal
import io.github.adrianrevilla009.vivara.videosessions.application.RoomBook
import io.github.adrianrevilla009.vivara.videosessions.application.Rounds
import io.github.adrianrevilla009.vivara.videosessions.application.Summary
import io.github.adrianrevilla009.vivara.videosessions.application.Work
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Busy
import io.github.adrianrevilla009.vivara.videosessions.domain.FreeText
import io.github.adrianrevilla009.vivara.videosessions.domain.Hours
import io.github.adrianrevilla009.vivara.videosessions.domain.Label
import io.github.adrianrevilla009.vivara.videosessions.domain.Offer
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import io.github.adrianrevilla009.vivara.videosessions.domain.Question
import io.github.adrianrevilla009.vivara.videosessions.domain.Status
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Optional
import java.util.concurrent.Callable
import java.util.concurrent.Executors

@SpringBootTest(
    classes = [StoresTest.App::class],
    properties = [
        "spring.flyway.locations=classpath:db/platform,classpath:db/migration",
        "spring.main.web-application-type=none",
        "vivara.livekit.url=http://localhost:1",
        "vivara.livekit.public-url=wss://video",
        "vivara.livekit.api-key=vivara",
        "vivara.livekit.api-secret=a-secret-for-tests-of-32-letters-or-more",
    ],
)
@Suppress("LongParameterList") // one per port under test
class StoresTest
    @Autowired
    constructor(
        private val work: Work,
        private val log: CommandLog,
        private val offers: Offers,
        private val appointments: Appointments,
        private val rounds: Rounds,
        private val book: RoomBook,
        private val notes: Notes,
        private val consents: Consents,
        private val members: Members,
        private val jdbc: JdbcTemplate,
    ) {
        @EnableAutoConfiguration
        @ComponentScan
        class App {
            @Bean
            fun time() = TimeSource.system()
        }

        private val gym = TenantId.new()
        private val eva = person("Eva")
        private val leo = person("Leo")
        private val ana = person("Ana")
        private val now = Instant.now().truncatedTo(ChronoUnit.HOURS)
        private val half = Duration.ofMinutes(30)
        private val question = checkNotNull(Question.of("Alergias, ¿cuáles?"))
        private val words = checkNotNull(FreeText.note("Nuts\nand more"))

        private fun person(name: String) = Person(ActorId.new(), label(name))

        private fun label(text: String) = checkNotNull(Label.of(text))

        private fun offer(professional: Person = eva) =
            Offer(
                professional,
                label("Nutrición"),
                half,
                Duration.ofMinutes(5),
                ZoneId.of("Europe/Madrid"),
                listOf(Hours(DayOfWeek.MONDAY, LocalTime.of(10, 0), LocalTime.of(14, 0))),
                listOf(question),
            )

        private fun appointment(
            startsAt: Instant = now + Duration.ofHours(2),
            client: Person = leo,
            professional: Person = eva,
        ) = offer(professional).appointment(AppointmentId(UuidV7.generate()), client, startsAt)

        private fun <T : Any> run(work: () -> T) = this.work.run(gym, work)

        private fun <T : Any> `as`(
            person: Person,
            work: () -> T,
        ) = this.work.run(gym, person.id, work)

        /** The same person in another tenant. */
        private fun <T : Any> elsewhere(
            person: Person,
            work: () -> T,
        ) = this.work.run(TenantId.new(), person.id, work)

        private fun <T : Any> maybe(
            tenant: TenantId = gym,
            work: () -> T?,
        ): T? = this.work.run(tenant) { Optional.ofNullable(work()) }.orElse(null)

        private fun added(appointment: Appointment) =
            appointment.also { run { appointments.add(it, now) } shouldBe true }

        @Test
        fun `an offer comes back as it was, for its tenant only`() {
            run { offers.save(offer()) }
            val changed = offer().copy(title = label("Yoga"), hours = emptyList(), questions = emptyList())

            run { offers.all() } shouldBe listOf(offer())
            run { offers.save(changed) }
            maybe { offers.of(eva.id) } shouldBe changed
            maybe(TenantId.new()) { offers.of(eva.id) } shouldBe null
            run { offers.remove(eva.id) }
            run { offers.all() } shouldBe emptyList()
        }

        @Test
        fun `an appointment comes back as it was, for its tenant only`() {
            val one = added(appointment())
            maybe { appointments.find(one.id) } shouldBe one
            maybe(TenantId.new()) { appointments.find(one.id) } shouldBe null

            val open = one.copy(status = Status.OPEN, revision = 2)
            run { appointments.save(open) }
            maybe { appointments.lock(one.id) } shouldBe open
        }

        @Test
        fun `both people find what they have, in the order of its start`() {
            val late = added(appointment(now + Duration.ofHours(5)))
            val soon = added(appointment(now + Duration.ofHours(1), client = ana))
            val past = added(appointment(now - Duration.ofHours(3)))
            val gone = added(appointment(now + Duration.ofHours(8))).copy(status = Status.CANCELLED)
            run { appointments.save(gone) }

            run { appointments.of(eva.id, now) } shouldContainExactly listOf(soon, late, gone)
            run { appointments.of(leo.id, now - Duration.ofDays(1)) } shouldContainExactly listOf(past, late, gone)
            run { appointments.coming(eva.id, now) } shouldContainExactly listOf(soon, late)
            run { appointments.unfinished(eva.id) } shouldContainExactly listOf(past, soon, late)
            run { appointments.busy(setOf(leo.id, ana.id), now) } shouldContainExactlyInAnyOrder
                listOf(late, soon).map { Busy(it.startsAt, it.endsAt) }
        }

        @Test
        fun `nobody has two appointments at a time`() {
            val one = added(appointment())
            val overlapping = one.startsAt + Duration.ofMinutes(20)

            val others =
                listOf(
                    appointment(overlapping, client = ana),
                    appointment(overlapping, client = leo, professional = ana),
                    appointment(overlapping, client = eva, professional = ana),
                )
            others.forEach {
                run { appointments.add(it, now) } shouldBe false
                maybe { appointments.find(it.id) } shouldBe null
            }
            // Ana is as free as before, and back to back is fine.
            added(appointment(one.endsAt, client = ana))
            run { appointments.save(one.copy(status = Status.CANCELLED)) }
            added(appointment(one.startsAt))
        }

        @Test
        fun `of many who want one slot one gets it`() {
            val wanted = List(8) { appointment(client = person("Client $it")) }

            val got =
                Executors.newFixedThreadPool(8).use { pool ->
                    pool.invokeAll(wanted.map { Callable { run { appointments.add(it, now) } } }).map { it.get() }
                }

            got.count { it } shouldBe 1
        }

        @Test
        fun `of many professionals one gets a client at one time`() {
            val wanted = List(8) { appointment(professional = person("Coach $it")) }

            val got =
                Executors.newFixedThreadPool(8).use { pool ->
                    pool.invokeAll(wanted.map { Callable { run { appointments.add(it, now) } } }).map { it.get() }
                }

            got.count { it } shouldBe 1
        }

        @Test
        fun `rooms that nobody closed are found in every tenant`() {
            val left = added(appointment(now - Duration.ofHours(3)))
            val never = added(appointment(now - Duration.ofHours(5)))
            run {
                book.opened(left.id)
                appointments.save(left.copy(status = Status.OPEN))
                appointments.save(never.copy(status = Status.OPEN))
                // Whoever closes the room of an open session is late: it was opened again.
                book.closed(left.id)
            }
            rounds.overdue(left.endsAt + half) shouldContain (gym to left.id)
            rounds.overdue(left.endsAt) shouldNotContain (gym to left.id)
            rounds.overdue(now) shouldNotContain (gym to never.id)

            run { appointments.save(left.copy(status = Status.ENDED)) }
            rounds.leftRooms() shouldNotContain (gym to left.id)
            run { jdbc.update("UPDATE appointment SET room_since = room_since - interval '3 minutes'") }
            rounds.leftRooms() shouldContain (gym to left.id)
            // Whoever closes it takes it first, and only one does.
            List(2) { run { book.claim(left.id) } } shouldBe listOf(true, false)
            rounds.leftRooms() shouldNotContain (gym to left.id)
            run { book.closed(left.id) }
            rounds.leftRooms() shouldNotContain (gym to left.id)
        }

        @Test
        fun `answers belong to the client and are read by the professional`() {
            val one = added(appointment())
            val none = checkNotNull(FreeText.answer(""))
            `as`(leo) { notes.answer(one, listOf(none)) }
            `as`(leo) { notes.answer(one, listOf(words)) }

            listOf(leo, eva).forEach { `as`(it) { notes.answers(one.id) } shouldBe listOf(words) }
            `as`(ana) { notes.answers(one.id) } shouldBe emptyList()
            run { notes.answers(one.id) } shouldBe emptyList()
            listOf(leo, eva).forEach { elsewhere(it) { notes.answers(one.id) } shouldBe emptyList() }
            shouldThrow<DataAccessException> { `as`(eva) { notes.answer(one, listOf(none)) } }
        }

        @Test
        fun `a private note is seen by its author alone`() {
            val one = added(appointment())
            `as`(eva) { notes.write(one, words) }

            fun note(person: Person) = `as`(person) { Optional.ofNullable(notes.note(one.id)) }.orElse(null)

            note(eva) shouldBe words
            listOf(leo, ana).forEach { note(it) shouldBe null }
            maybe { notes.note(one.id) } shouldBe null
            elsewhere(eva) { listOfNotNull(notes.note(one.id)) } shouldBe emptyList()
            shouldThrow<DataAccessException> { `as`(leo) { notes.write(one, words) } }
        }

        @Test
        fun `the client sees a summary once it is shared and never changes it`() {
            val one = added(appointment())

            fun summary(person: Person) = `as`(person) { Optional.ofNullable(notes.summary(one.id)) }.orElse(null)
            `as`(eva) { notes.write(one, Summary(words, false)) }
            summary(eva) shouldBe Summary(words, false)
            summary(leo) shouldBe null

            `as`(eva) { notes.write(one, Summary(words, true)) }
            summary(leo) shouldBe Summary(words, true)
            summary(ana) shouldBe null
            maybe { notes.summary(one.id) } shouldBe null
            listOf(leo, eva).forEach {
                elsewhere(it) { listOfNotNull(notes.summary(one.id)) } shouldBe emptyList()
            }
            // Of two writes at the same time either may be the last.
            `as`(eva) { notes.write(one, Summary(words, false)) }
            summary(leo) shouldBe Summary(words, true)
            shouldThrow<DataAccessException> { `as`(leo) { notes.write(one, Summary(words, false)) } }
        }

        @Test
        fun `the newest answer about health data counts in every tenant`() {
            fun agreed(tenant: TenantId) = maybe(tenant) { consents.agreedTo(leo.id) }

            fun answer(
                version: Int?,
                at: Instant,
            ) = work.asPerson(leo.id) { consents.record(leo.id, version, at) }
            agreed(gym) shouldBe null
            answer(2, now)
            answer(null, now - half)
            listOf(gym, TenantId.new()).map(::agreed) shouldBe listOf(2, 2)
            answer(null, now + half)
            agreed(gym) shouldBe null
            // Nobody but the person whose answer it is.
            shouldThrow<DataAccessException> { run { consents.record(leo.id, 2, now + Duration.ofHours(1)) } }
        }

        @Test
        fun `the newest word about a member counts`() {
            run { members.hasLeft(leo.id) } shouldBe false
            run { members.note(leo.id, false, false, now) } shouldBe true
            run { members.note(leo.id, true, true, now - half) } shouldBe false
            run { members.hasLeft(leo.id) } shouldBe true
            work.run(TenantId.new()) { members.hasLeft(leo.id) } shouldBe false
            run { members.note(leo.id, true, false, now + half) } shouldBe true
            run { members.hasLeft(leo.id) to members.offersNoMore(leo.id) } shouldBe (false to true)
            run { members.note(leo.id, true, true, now + half) } shouldBe true
            run { members.offersNoMore(leo.id) } shouldBe false
            run { members.offersNoMore(eva.id) } shouldBe false
        }

        @Test
        fun `whoever locks the same people waits, in whatever order they are named`() {
            val turns = StringBuffer()

            fun take(
                name: String,
                vararg people: Person,
            ) = Callable {
                run {
                    members.lock(gym, people.map { it.id })
                    turns.append(name)
                    Thread.sleep(HESITATION)
                    turns.append(name)
                }
            }
            Executors.newFixedThreadPool(2).use { pool ->
                pool.invokeAll(listOf(take("a", eva, leo), take("b", leo, eva))).forEach { it.get() }
            }

            "$turns".chunked(2) shouldContainExactlyInAnyOrder listOf("aa", "bb")
        }

        @Test
        fun `a command that was refused may be tried again, a done one is not repeated`() {
            val print = Fingerprint.of(Actor.User(leo.id), "book")
            val key = IdempotencyKey("a-valid-key")

            fun once(
                print: Fingerprint,
                result: Outcome<Refusal, String>,
            ) = run { log.once(gym, key, print) { result } }

            once(print, Outcome.failure(Refusal.TOO_MANY)) shouldBe Outcome.failure(Refusal.TOO_MANY)
            once(print, Outcome.success("1")) shouldBe Outcome.success("1")
            once(print, Outcome.success("2")) shouldBe Outcome.success("1")
            once(Fingerprint.of(Actor.User(ana.id), "book"), Outcome.success("3")) shouldBe
                Outcome.failure(Refusal.KEY_REUSED)
        }

        companion object {
            private const val HESITATION = 200L

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
