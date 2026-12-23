package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.Booking
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.BookingRules
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus
import io.github.adrianrevilla009.vivara.booking.domain.Capacity
import io.github.adrianrevilla009.vivara.booking.domain.Changed
import io.github.adrianrevilla009.vivara.booking.domain.CheckInCode
import io.github.adrianrevilla009.vivara.booking.domain.ClassSession
import io.github.adrianrevilla009.vivara.booking.domain.ClassType
import io.github.adrianrevilla009.vivara.booking.domain.ClassTypeId
import io.github.adrianrevilla009.vivara.booking.domain.CreditAction
import io.github.adrianrevilla009.vivara.booking.domain.Label
import io.github.adrianrevilla009.vivara.booking.domain.Location
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.Policy
import io.github.adrianrevilla009.vivara.booking.domain.Room
import io.github.adrianrevilla009.vivara.booking.domain.RoomId
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.booking.domain.SessionStatus
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClass
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClassId
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** One tenant in memory, with the use cases on top. A Monday at noon in Madrid. */
class Gym {
    val time = SteppableTimeSource(Instant.parse("2026-06-01T10:00:00Z"))
    val tenant = TenantId.new()
    val sessions = linkedMapOf<SessionId, ClassSession>()
    val bookings = linkedMapOf<BookingId, Booking>()
    val events = mutableListOf<Changed>()
    val trail = mutableListOf<String>()
    val asked = mutableListOf<Triple<BookingId, CreditAction, Int>>()
    private var inWork = false
    private var keys = 0
    private var codes = 0

    private val work =
        object : Work {
            override fun <T : Any> run(
                tenant: TenantId,
                work: () -> T,
            ): T {
                check(!inWork) { "No transaction in a transaction" }
                inWork = true
                return try {
                    work()
                } finally {
                    inWork = false
                }
            }

            override fun tenantsWithWeeklyClasses() = listOf(tenant)

            override fun unpaidSince(before: Instant) =
                bookings.values
                    .filter { booking -> booking.payingSince?.let { it < before } == true }
                    .map { tenant to it.id }
        }
    private val answers = mutableMapOf<IdempotencyKey, Pair<Fingerprint, String>>()
    private val log =
        CommandLog { _, key, fingerprint, command ->
            check(inWork)
            val known = answers[key]
            when {
                known == null -> command().also { it.getOrNull()?.let { id -> answers[key] = fingerprint to id } }
                known.first == fingerprint -> Outcome.success(known.second)
                else -> refused(Refusal.KEY_REUSED)
            }
        }
    private val places = MemoryPlaces()
    private val types = MemoryTypes()
    private val weekly = MemoryWeekly()
    private val policies = MemoryPolicies()
    private val sessionStore = MemorySessions()
    private val bookingStore = MemoryBookings()
    private val timetable = MemoryTimetable()
    private val members = MemoryMembers()
    private val till = Till { _, booking, action, credits, _ -> asked += Triple(booking.id, action, credits) }
    private val writer = Trail { _, _, action, _, _ -> trail += action.also { check(inWork) } }
    private val lists = ClassLists(sessionStore, bookingStore, { _, _, changed, _ -> events += changed }, till, time)
    private val nextCode =
        Codes { CheckInCode("%08d".format(codes++).map { CheckInCode.ALPHABET[it - '0'] }.joinToString("")) }
    private val plans = Plans(places, types, weekly, sessionStore, policies)
    private val planning = Planning(work, log, places)
    val keep = KeepPlaces(work, planning, plans, writer, time)
    val plan = PlanClasses(work, planning, plans, lists, writer, time)
    val book = BookClasses(work, log, lists, bookingStore, policies, members, timetable, nextCode, time)
    val run = RunClasses(work, log, lists, bookingStore, members, timetable, writer, nextCode, time)

    val failed = mutableListOf<BookingId>()

    /** Nobody can read this one. */
    var broken: BookingId? = null
    val settle = SettlePayments(work, lists, bookingStore, time) { booking, _ -> failed += booking }

    val staff = somebody("$CLASSES_MANAGE", "$BOOKINGS_MANAGE")

    fun somebody(vararg permissions: String) =
        RequestContext(tenant, Actor.User(ActorId.new()), permissions.map(::Permission).toSet())

    fun key() = IdempotencyKey("key-number-${keys++}")

    fun label(text: String) = checkNotNull(Label.of(text))

    fun seats(count: Int) = checkNotNull(Capacity.of(count))

    fun room(): RoomId {
        val location = keep.addLocation(staff, key(), label("Centro"), MADRID).got()
        return keep.addRoom(staff, key(), location, label("Sala"), seats(50)).got()
    }

    fun type(
        capacity: Int = 2,
        waitlist: Int = 2,
        credits: Int = 0,
    ): ClassTypeId {
        val rules = BookingRules(Duration.ofDays(7), Duration.ofHours(12), waitlist, credits)
        return keep
            .addType(
                staff,
                key(),
                NewClassType(label("Yoga"), Duration.ofHours(1), seats(capacity), rules),
            ).got()
    }

    /** A class tomorrow at 18:00, which is 30 hours from now. */
    fun tomorrow(
        capacity: Int = 2,
        waitlist: Int = 2,
        time: LocalTime = SIX,
        room: RoomId = room(),
        credits: Int = 0,
    ): SessionId {
        val placement = Placement(type(capacity, waitlist, credits), room, null)
        return plan.addSession(staff, key(), NewSession(placement, TOMORROW, time)).got()
    }

    fun <T> Outcome<Refusal, T>.got(): T = checkNotNull(getOrNull()) { "$this" }

    private inner class MemoryPlaces : Places {
        val locations = mutableListOf<Location>()
        val rooms = mutableListOf<Room>()
        val closed = mutableSetOf<Pair<LocationId, LocalDate>>()

        override fun lockPlanning(tenant: TenantId) = check(inWork)

        override fun locations() = locations.toList()

        override fun rooms() = rooms.toList()

        override fun add(location: Location) {
            locations += location
        }

        override fun add(room: Room) {
            rooms += room
        }

        override fun closedDays(location: LocationId) = closed.filter { it.first == location }.map { it.second }.toSet()

        override fun close(
            location: LocationId,
            date: LocalDate,
        ) {
            closed += location to date
        }

        override fun reopen(
            location: LocationId,
            date: LocalDate,
        ) {
            closed -= location to date
        }
    }

    private inner class MemoryTypes : ClassTypes {
        val types = mutableListOf<ClassType>()

        override fun all() = types.toList()

        override fun find(id: ClassTypeId) = types.find { it.id == id }

        override fun add(type: ClassType) {
            types += type
        }
    }

    private inner class MemoryWeekly : WeeklyClasses {
        val classes = mutableListOf<WeeklyClass>()

        override fun all() = classes.toList()

        override fun find(id: WeeklyClassId) = classes.find { it.id == id }

        override fun add(weekly: WeeklyClass) {
            classes += weekly
        }

        override fun remove(id: WeeklyClassId) {
            classes.removeIf { it.id == id }
        }
    }

    private inner class MemoryMembers : Members {
        val news = mutableMapOf<ActorId, Pair<Boolean, Instant>>()

        override fun note(
            person: ActorId,
            here: Boolean,
            at: Instant,
        ): Boolean {
            check(inWork)
            val fresh = news[person]?.let { at >= it.second } ?: true
            if (fresh) news[person] = here to at
            return fresh
        }

        override fun hasLeft(person: ActorId) = news[person]?.first == false
    }

    private inner class MemoryPolicies : Policies {
        var policy = Policy.DEFAULT

        override fun current() = policy

        override fun set(policy: Policy) {
            this.policy = policy
        }
    }

    private inner class MemorySessions : Sessions {
        override fun add(session: ClassSession): Boolean {
            val known =
                sessions.values.any {
                    it.weekly != null && it.weekly == session.weekly &&
                        it.startsAt == session.startsAt
                }
            val fits = !known && !clashes(session)
            if (fits) sessions[session.id] = session
            return fits
        }

        override fun clashes(session: ClassSession) =
            sessions.values.any {
                it.status != SessionStatus.CANCELLED &&
                    it.startsAt < session.endsAt &&
                    it.endsAt > session.startsAt &&
                    (it.room == session.room || (it.instructor != null && it.instructor == session.instructor))
            }

        override fun lock(id: SessionId) = sessions[id].also { check(inWork) }

        override fun save(
            id: SessionId,
            status: SessionStatus,
        ) {
            sessions.computeIfPresent(id) { _, session -> session.copy(status = status) }
        }

        override fun comingOf(
            weekly: WeeklyClassId,
            now: Instant,
        ) = coming(now).filter { it.weekly == weekly }

        override fun comingAt(
            location: LocationId,
            now: Instant,
        ) = coming(now).filter { it.location == location }

        private fun coming(now: Instant) =
            sessions.values.filter { it.status == SessionStatus.SCHEDULED && it.startsAt > now }
    }

    private inner class MemoryBookings : Bookings {
        override fun lockPerson(
            tenant: TenantId,
            person: ActorId,
        ) = check(inWork)

        override fun of(session: SessionId) = bookings.values.filter { it.session == session }

        override fun find(id: BookingId) = bookings[id].also { check(id != broken) { "The booking is broken" } }

        override fun find(code: CheckInCode) = bookings.values.find { it.code == code }

        override fun upcoming(
            person: ActorId,
            now: Instant,
        ) = bookings.values.filter { it.person == person && it.status.isOpen && start(it) > now }

        override fun strikes(
            person: ActorId,
            since: Instant,
        ) = bookings.values.count {
            val strike = it.status == BookingStatus.LATE_CANCELLED || it.status == BookingStatus.MISSED
            it.person == person && strike && start(it) > since
        }

        override fun save(booking: Booking) {
            bookings[booking.id] = booking
        }

        private fun start(booking: Booking) = sessions.getValue(booking.session).startsAt
    }

    private inner class MemoryTimetable : Timetable {
        override fun between(
            from: Instant,
            to: Instant,
            person: ActorId,
        ) = sessions.values
            .filter { it.startsAt >= from && it.startsAt < to }
            .sortedBy { it.startsAt }
            .map { entry(it, person) }

        override fun find(
            id: SessionId,
            person: ActorId,
        ) = sessions[id]?.let { entry(it, person) }

        override fun of(
            person: ActorId,
            from: Instant,
        ) = sessions.values
            .filter { it.startsAt >= from }
            .map { entry(it, person) }
            .filter { it.mine != null }

        private fun entry(
            session: ClassSession,
            person: ActorId,
        ): TimetableEntry {
            val all = bookings.values.filter { it.session == session.id }
            val waiting = all.count { it.status == BookingStatus.WAITING }
            return TimetableEntry(
                session,
                all.count { it.status.takesSeat },
                waiting,
                all.lastOrNull {
                    it.person ==
                        person
                },
            )
        }
    }

    companion object {
        val MADRID: ZoneId = ZoneId.of("Europe/Madrid")
        val TODAY: LocalDate = LocalDate.parse("2026-06-01")
        val TOMORROW: LocalDate = TODAY.plusDays(1)
        val SIX: LocalTime = LocalTime.of(18, 0)
    }
}
