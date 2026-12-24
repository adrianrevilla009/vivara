package io.github.adrianrevilla009.vivara.videosessions.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Busy
import io.github.adrianrevilla009.vivara.videosessions.domain.Change
import io.github.adrianrevilla009.vivara.videosessions.domain.FreeText
import io.github.adrianrevilla009.vivara.videosessions.domain.Hours
import io.github.adrianrevilla009.vivara.videosessions.domain.Label
import io.github.adrianrevilla009.vivara.videosessions.domain.Offer
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import io.github.adrianrevilla009.vivara.videosessions.domain.Question
import io.github.adrianrevilla009.vivara.videosessions.domain.Status
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

fun personOf(name: String) = Person(ActorId(UUID.nameUUIDFromBytes(name.toByteArray())), checkNotNull(Label.of(name)))

/** A practice in memory: every port of the service, with one professional who works every day. */
class Practice(
    val time: SteppableTimeSource = SteppableTimeSource(Instant.parse("2027-01-11T07:00:00Z")),
) : Work,
    Offers,
    Appointments,
    Rounds,
    RoomBook,
    Notes,
    Consents,
    Members,
    Rooms {
    val tenant = TenantId(UUID(0, 7))
    val eva = personOf("Eva")
    val leo = personOf("Leo")
    val ana = personOf("Ana")
    val offers = mutableMapOf<ActorId, Offer>()
    val kept = mutableMapOf<AppointmentId, Appointment>()
    val book = mutableSetOf<AppointmentId>()
    val published = mutableListOf<Triple<Change, ActorId?, Appointment>>()
    val read = mutableListOf<List<Any>>()
    val locked = mutableSetOf<ActorId>()

    /** Happens while the video server makes a room. */
    var meanwhile: () -> Unit = {}
    val openRooms = mutableSetOf<AppointmentId>()
    var roomsAway = false
    var reader: ActorId? = null
    private val answers = mutableMapOf<AppointmentId, List<FreeText>>()
    private val privateNotes = mutableMapOf<AppointmentId, FreeText>()
    private val summaries = mutableMapOf<AppointmentId, Summary>()
    private val consents = mutableMapOf<ActorId, Pair<Int?, Instant>>()
    private val members = mutableMapOf<ActorId, Triple<Boolean, Boolean, Instant>>()
    private val commands = mutableMapOf<String, Outcome<Refusal, String>>()

    private val log =
        CommandLog { _, key, fingerprint, command ->
            val name = "${key.value} ${fingerprint.value}"
            commands[name] ?: command().also { if (it is Outcome.Success) commands[name] = it }
        }
    private val events =
        AppointmentEvents { _, appointment, change, by, _ -> published += Triple(change, by, appointment) }
    private val access = AccessLog { _, actor, what, id, client -> read += listOf(what, actor, id, client) }

    val keepOffers = KeepOffers(this, this, this, this, time)
    val bookings = BookAppointments(this, log, this, this, this, events, time)
    val sessions = HoldSessions(this, this, this, this, this, this, events, time)
    val notes = KeepNotes(this, this, this, this, this, access)

    init {
        offers[eva.id] = offer()
        listOf(eva, leo, ana).forEach { consents[it.id] = 1 to Instant.EPOCH }
    }

    fun offer(professional: Person = eva) =
        Offer(
            professional,
            checkNotNull(Label.of("Nutrition")),
            Duration.ofMinutes(30),
            Duration.ZERO,
            ZoneId.of("Europe/Madrid"),
            DayOfWeek.entries.map { Hours(it, LocalTime.parse("10:00"), LocalTime.parse("14:00")) },
            listOfNotNull(Question.of("Allergies?"), Question.of("Goal?")),
        )

    fun context(person: Person) =
        RequestContext(
            tenant,
            Actor.User(person.id),
            if (person == eva) setOf(APPOINTMENTS_MANAGE) else emptySet(),
        )

    override fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T {
        reader = person
        return run(tenant, work).also { reader = null }
    }

    override fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T = work().also { locked.clear() }

    override fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T = work()

    override fun all() = offers.values.toList()

    override fun of(professional: ActorId) = offers[professional]

    override fun save(offer: Offer) {
        check(offer.professional.id in locked) { "They may be leaving right now" }
        offers[offer.professional.id] = offer
    }

    override fun remove(professional: ActorId) {
        offers -= professional
    }

    override fun find(id: AppointmentId) = kept[id]

    override fun lock(id: AppointmentId) = kept[id]

    override fun of(
        person: ActorId,
        since: Instant,
    ) = kept.values.filter { it.concerns(person) && it.endsAt > since }.sortedBy { it.startsAt }

    override fun coming(
        person: ActorId,
        now: Instant,
    ) = of(person, now).filter { it.startsAt > now && it.status == Status.BOOKED }

    override fun countMade(
        client: ActorId,
        since: Instant,
    ) = made.count { (who, at) -> who == client && at > since }

    override fun unfinished(person: ActorId) = of(person, Instant.EPOCH).filterNot { it.isOver }

    override fun busy(
        people: Collection<ActorId>,
        now: Instant,
    ) = kept.values.filter { !it.isOver && people.any(it::concerns) }.map { Busy(it.startsAt, it.endsAt) }

    private val made = mutableListOf<Pair<ActorId, Instant>>()

    override fun add(
        appointment: Appointment,
        now: Instant,
    ): Boolean {
        val people = listOf(appointment.professional.id, appointment.client.id)
        check(locked.containsAll(people)) { "They may be leaving right now" }
        val free = busy(people, time.now()).none { it.from < appointment.endsAt && appointment.startsAt < it.to }
        if (free) {
            save(appointment)
            made += appointment.client.id to now
        }
        return free
    }

    override fun save(appointment: Appointment) {
        kept[appointment.id] = appointment
    }

    override fun overdue(end: Instant) =
        kept.values.filter { it.status == Status.OPEN && it.endsAt < end }.map { tenant to it.id }

    override fun leftRooms() = book.filter { kept.getValue(it).status != Status.OPEN }.map { tenant to it }

    override fun opened(id: AppointmentId) {
        book += id
    }

    override fun closed(id: AppointmentId) {
        if (kept.getValue(id).status != Status.OPEN) book -= id
    }

    override fun claim(id: AppointmentId) = id in book && kept.getValue(id).status != Status.OPEN

    override fun open(
        id: AppointmentId,
        emptyFor: Duration,
    ) {
        if (roomsAway) throw RoomsAway()
        meanwhile()
        openRooms += id
    }

    override fun close(id: AppointmentId) {
        if (roomsAway) throw RoomsAway()
        openRooms -= id
    }

    override fun ticket(
        id: AppointmentId,
        person: Person,
        now: Instant,
    ) = Ticket("wss://video", "$id ${person.name}")

    // Like the policies of the tables: whoever may not read finds nothing.
    override fun answers(id: AppointmentId) = answers[id].orEmpty()

    override fun answer(
        appointment: Appointment,
        answers: List<FreeText>,
    ) {
        this.answers[appointment.id] = answers
    }

    override fun note(id: AppointmentId) = privateNotes[id]

    override fun write(
        appointment: Appointment,
        note: FreeText,
    ) {
        privateNotes[appointment.id] = note
    }

    override fun summary(id: AppointmentId) =
        summaries[id]?.takeIf { it.shared || kept.getValue(id).professional.id == reader }

    override fun write(
        appointment: Appointment,
        summary: Summary,
    ) {
        val isShared = summary.shared || summaries[appointment.id]?.shared == true
        summaries[appointment.id] = summary.copy(shared = isShared)
    }

    override fun agreedTo(person: ActorId) = consents[person]?.first

    override fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    ) {
        consents[person] = version to at
    }

    override fun lock(
        tenant: TenantId,
        people: Collection<ActorId>,
    ) {
        locked += people
    }

    override fun note(
        person: ActorId,
        here: Boolean,
        offering: Boolean,
        at: Instant,
    ): Boolean {
        check(person in locked) { "They may be booking right now" }
        val isNews = members[person]?.let { it.third <= at } ?: true
        if (isNews) members[person] = Triple(here, offering, at)
        return isNews
    }

    override fun hasLeft(person: ActorId) = members[person]?.first == false

    override fun offersNoMore(person: ActorId) = members[person]?.let { it.first && it.second } == false
}
