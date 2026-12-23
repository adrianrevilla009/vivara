package io.github.adrianrevilla009.vivara.booking.adapters.outbound

import io.github.adrianrevilla009.vivara.booking.application.BookingEvents
import io.github.adrianrevilla009.vivara.booking.application.Bookings
import io.github.adrianrevilla009.vivara.booking.application.ClassTypes
import io.github.adrianrevilla009.vivara.booking.application.Codes
import io.github.adrianrevilla009.vivara.booking.application.CommandLog
import io.github.adrianrevilla009.vivara.booking.application.Members
import io.github.adrianrevilla009.vivara.booking.application.Places
import io.github.adrianrevilla009.vivara.booking.application.Policies
import io.github.adrianrevilla009.vivara.booking.application.Refusal
import io.github.adrianrevilla009.vivara.booking.application.Sessions
import io.github.adrianrevilla009.vivara.booking.application.Till
import io.github.adrianrevilla009.vivara.booking.application.Timetable
import io.github.adrianrevilla009.vivara.booking.application.Trail
import io.github.adrianrevilla009.vivara.booking.application.WeeklyClasses
import io.github.adrianrevilla009.vivara.booking.application.Work
import io.github.adrianrevilla009.vivara.booking.domain.Booking
import io.github.adrianrevilla009.vivara.booking.domain.BookingChange
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.BookingRules
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus
import io.github.adrianrevilla009.vivara.booking.domain.Capacity
import io.github.adrianrevilla009.vivara.booking.domain.Changed
import io.github.adrianrevilla009.vivara.booking.domain.ClassType
import io.github.adrianrevilla009.vivara.booking.domain.ClassTypeId
import io.github.adrianrevilla009.vivara.booking.domain.CreditAction
import io.github.adrianrevilla009.vivara.booking.domain.Instructor
import io.github.adrianrevilla009.vivara.booking.domain.Label
import io.github.adrianrevilla009.vivara.booking.domain.Location
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.Policy
import io.github.adrianrevilla009.vivara.booking.domain.Room
import io.github.adrianrevilla009.vivara.booking.domain.RoomId
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.booking.domain.SessionStatus
import io.github.adrianrevilla009.vivara.booking.domain.Slot
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClass
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClassId
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.dao.DuplicateKeyException
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Suppress("LongParameterList") // one per port under test
@SpringBootTest(
    classes = [StoresTest.App::class],
    properties = ["spring.flyway.locations=classpath:db/platform,classpath:db/migration"],
)
class StoresTest
    @Autowired
    constructor(
        private val work: Work,
        private val places: Places,
        private val types: ClassTypes,
        private val weekly: WeeklyClasses,
        private val policies: Policies,
        private val sessions: Sessions,
        private val bookings: Bookings,
        private val members: Members,
        private val timetable: Timetable,
        private val events: BookingEvents,
        private val till: Till,
        private val log: CommandLog,
        private val trail: Trail,
        private val codes: Codes,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @ComponentScan
        class App

        private val tenant = TenantId.new()
        private val zone = ZoneId.of("Europe/Madrid")
        private val date = LocalDate.of(2099, 6, 10)
        private val six = LocalTime.of(18, 0)
        private val eva = Instructor(ActorId.new(), label("Eva"))
        private val before = Instant.parse("2099-06-01T00:00:00Z")

        private fun label(text: String) = checkNotNull(Label.of(text))

        private fun seats(count: Int) = checkNotNull(Capacity.of(count))

        private fun <T : Any> run(work: () -> T) = this.work.run(tenant, work)

        private fun slot(instructor: Instructor? = null): Slot {
            val location = Location(LocationId(UuidV7.generate()), label("Centro"), zone)
            val rules = BookingRules(Duration.ofDays(7), Duration.ofHours(12), 5)
            val type = ClassType(ClassTypeId(UuidV7.generate()), label("Yoga"), Duration.ofHours(1), seats(12), rules)
            val room = Room(RoomId(UuidV7.generate()), location.id, label("Sala"), seats(20))
            run {
                places.lockPlanning(tenant)
                places.add(location)
                places.add(room)
                types.add(type)
            }
            return Slot(type, location, room, instructor)
        }

        private fun Slot.at(
            time: LocalTime = six,
            weekly: WeeklyClassId? = null,
        ) = session(SessionId(UuidV7.generate()), date, time, weekly)

        private fun booking(
            session: SessionId,
            status: BookingStatus = BookingStatus.BOOKED,
            person: ActorId = ActorId.new(),
        ) = Booking(BookingId(UuidV7.generate()), session, person, status, codes.next(), before, before)

        @Test
        fun `the plan survives the database`() {
            val slot = slot(eva)
            val plan = WeeklyClass(WeeklyClassId(UuidV7.generate()), slot, DayOfWeek.WEDNESDAY, six, date, date)
            val open =
                plan.copy(
                    id = WeeklyClassId(UuidV7.generate()),
                    slot = slot.copy(instructor = null),
                    until = null,
                )
            run {
                weekly.add(plan)
                weekly.add(open)
                places.close(slot.location.id, date)
                places.close(slot.location.id, date)
            }

            run { places.locations() } shouldContainExactly listOf(slot.location)
            run { places.rooms() } shouldContainExactly listOf(slot.room)
            run { types.all() } shouldContainExactly listOf(slot.type)
            run { listOfNotNull(types.find(slot.type.id)) } shouldContainExactly listOf(slot.type)
            run { listOfNotNull(weekly.find(plan.id), weekly.find(open.id)) } shouldContainExactly listOf(plan, open)
            run { places.closedDays(slot.location.id) } shouldBe setOf(date)
            work.tenantsWithWeeklyClasses() shouldContain tenant

            run {
                places.reopen(slot.location.id, date)
                weekly.remove(plan.id)
                weekly.remove(open.id)
            }
            run { places.closedDays(slot.location.id) }.shouldBeEmpty()
            run { weekly.all() }.shouldBeEmpty()
            work.tenantsWithWeeklyClasses() shouldNotContain tenant
        }

        @Test
        fun `rules have a default until they are set`() {
            run { policies.current() } shouldBe Policy.DEFAULT
            listOf(Policy(1, 2), Policy(3, 4)).forEach { run { policies.set(it) } }
            run { policies.current() } shouldBe Policy(3, 4)
        }

        @Test
        fun `the database itself keeps one class per room, per instructor and per week`() {
            val slot = slot(eva)
            val id = WeeklyClassId(UuidV7.generate())
            val first = slot.at(weekly = id)
            run { sessions.add(first) } shouldBe true

            run { sessions.add(slot.copy(instructor = null).at(six.plusMinutes(59))) } shouldBe false
            run { sessions.add(slot(eva).at()) } shouldBe false
            run { sessions.clashes(slot(eva).at()) } shouldBe true
            run { sessions.clashes(slot().at()) } shouldBe false
            run { sessions.add(slot.at(six.plusHours(1))) } shouldBe true

            run { sessions.save(first.id, SessionStatus.CANCELLED) }
            run { sessions.add(slot.at(weekly = id)) } shouldBe false
            run { sessions.add(slot.at()) } shouldBe true
        }

        @Test
        fun `sessions are found by what they come from`() {
            val slot = slot(eva)
            val id = WeeklyClassId(UuidV7.generate())
            val (late, early) = slot.at(six.plusHours(3), id) to slot.at(weekly = id)
            run { listOf(late, early).forEach(sessions::add) }

            run { sessions.comingOf(id, before) } shouldContainExactly listOf(early, late)
            run { sessions.comingAt(slot.location.id, early.startsAt) } shouldContainExactly listOf(late)
            run { listOfNotNull(sessions.lock(early.id)) } shouldContainExactly listOf(early)
        }

        @Test
        fun `bookings are kept in order and found by id, code and person`() {
            val session = slot().at()
            val ana = ActorId.new()
            val first = booking(session.id, person = ana)
            val second = booking(session.id, BookingStatus.WAITING)
            run {
                sessions.add(session)
                bookings.lockPerson(tenant, ana)
                listOf(first, second).forEach(bookings::save)
            }
            val late = first.copy(status = BookingStatus.LATE_CANCELLED, revision = 2)

            // A changed row moves in the table; the order must not follow it.
            run { bookings.save(first) }
            run { bookings.of(session.id) } shouldContainExactly listOf(first, second)
            run { listOfNotNull(bookings.find(first.id), bookings.find(second.code)) } shouldContainExactly
                listOf(first, second)
            run { bookings.upcoming(ana, before) } shouldContainExactly listOf(first)
            run { bookings.upcoming(ana, session.startsAt) }.shouldBeEmpty()
            shouldThrow<DuplicateKeyException> { run { bookings.save(booking(session.id, person = ana)) } }

            run { bookings.save(late) }
            run { bookings.strikes(ana, before) } shouldBe 1
            run { bookings.strikes(ana, session.startsAt) } shouldBe 0

            val other = slot().at()
            run {
                sessions.add(other)
                bookings.save(booking(other.id, BookingStatus.MISSED, ana))
                bookings.save(booking(other.id, BookingStatus.MISSED))
            }
            run { bookings.strikes(ana, before) } shouldBe 2
        }

        @Test
        fun `only the newest word about a member counts`() {
            val ana = ActorId.new()
            run { members.hasLeft(ana) } shouldBe false

            run { members.note(ana, true, before.plusSeconds(1)) } shouldBe true
            run { members.note(ana, false, before) } shouldBe false
            run { members.hasLeft(ana) } shouldBe false
            run { members.note(ana, false, before.plusSeconds(2)) } shouldBe true
            run { members.hasLeft(ana) } shouldBe true
        }

        @Test
        fun `the timetable counts seats and shows the newest booking of who looks`() {
            val session = slot().at()
            val ana = ActorId.new()
            val left = booking(session.id, BookingStatus.CANCELLED, ana)
            val back = booking(session.id, BookingStatus.WAITING, ana)
            run {
                sessions.add(session)
                val others = listOf(BookingStatus.BOOKED, BookingStatus.MISSED).map { booking(session.id, it) }
                (others + left + back).forEach(bookings::save)
            }

            val seen = run { timetable.between(session.startsAt, session.endsAt, ana) }.single()

            seen.session shouldBe session
            listOf(seen.taken, seen.waiting) shouldBe listOf(2, 1)
            seen.mine shouldBe back
            run { listOfNotNull(timetable.find(session.id, ActorId.new())) }.single().mine shouldBe null
            run { timetable.of(ana, before) }.single().mine shouldBe back
            run { timetable.of(ana, session.endsAt) }.shouldBeEmpty()
            run { timetable.between(before, session.startsAt, ana) }.shouldBeEmpty()
        }

        @Test
        fun `a booking that waits for its payment is found once it waits too long`() {
            val slot = slot()
            val dear = slot.copy(type = slot.type.copy(rules = slot.type.rules.copy(credits = 3)))
            val session = dear.at()
            val paying = booking(session.id).copy(status = BookingStatus.PAYING, payingSince = before, movedUp = true)
            run {
                check(sessions.add(session))
                bookings.save(paying)
                till.ask(tenant, paying, CreditAction.PAY, 3, before)
            }
            run { checkNotNull(sessions.lock(session.id)) }.rules.credits shouldBe 3
            run { checkNotNull(bookings.find(paying.id)) } shouldBe paying
            run { bookings.upcoming(paying.person, before) } shouldContainExactly listOf(paying)
            run { checkNotNull(timetable.find(session.id, paying.person)) }.taken shouldBe 1
            work.unpaidSince(before) shouldNotContain (tenant to paying.id)
            work.unpaidSince(before.plusSeconds(1)) shouldContain (tenant to paying.id)
            run { bookings.save(paying.copy(status = BookingStatus.DECLINED, payingSince = null)) }
            work.unpaidSince(before.plusSeconds(1)) shouldNotContain (tenant to paying.id)
        }

        @Test
        fun `changes are published and commands run once`() {
            val session = slot(eva).at()
            val booking = booking(session.id)
            run {
                events.changed(tenant, session, Changed(booking, BookingChange.BOOKED), before)
                trail.record(tenant, Actor.System, "class.cancelled", "class" to "${session.id}", emptyMap())
            }

            fun once(what: String) =
                run {
                    log.once(tenant, IdempotencyKey("some-key"), Fingerprint.of(Actor.System, what)) {
                        Outcome.success(what)
                    }
                }
            once("a") shouldBe Outcome.success("a")
            once("b") shouldBe Outcome.failure(Refusal.KEY_REUSED)
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
