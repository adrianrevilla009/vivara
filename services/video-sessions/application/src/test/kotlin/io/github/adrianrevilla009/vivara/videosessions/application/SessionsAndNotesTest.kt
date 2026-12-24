package io.github.adrianrevilla009.vivara.videosessions.application

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Change
import io.github.adrianrevilla009.vivara.videosessions.domain.FreeText
import io.github.adrianrevilla009.vivara.videosessions.domain.Status
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class SessionsAndNotesTest {
    private val practice = Practice()
    private val start = Instant.parse("2027-01-11T09:00:00Z")
    private val eva = practice.context(practice.eva)
    private val leo = practice.context(practice.leo)
    private val ana = practice.context(practice.ana)
    private val id: AppointmentId =
        checkNotNull(
            practice.bookings
                .book(leo, IdempotencyKey("booking-1"), practice.leo, practice.eva.id, start)
                .getOrNull(),
        )
    private val status get() = practice.kept.getValue(id).status

    private fun text(value: String) = checkNotNull(FreeText.note(value))

    private fun traceOf(what: String) = listOf(what, eva.actor, id, practice.leo.id)

    private fun ticket(context: RequestContext) =
        practice.sessions
            .enter(context, id)
            .getOrNull()
            ?.ticket
            ?.token

    @Test
    fun `the client waits until the professional opens the room`() {
        refusal(practice.sessions.open(eva, id)) shouldBe Refusal.TOO_EARLY
        refusal(practice.sessions.enter(leo, id)) shouldBe Refusal.TOO_EARLY
        practice.openRooms.shouldBeEmpty()
        practice.time.advance(Duration.ofMinutes(110))

        ticket(leo) shouldBe null
        refusal(practice.sessions.enter(leo, id)) shouldBe null
        refusal(practice.sessions.open(leo, id)) shouldBe Refusal.NOT_ALLOWED
        refusal(practice.sessions.open(ana, id)) shouldBe Refusal.NOT_FOUND
        refusal(practice.sessions.enter(ana, id)) shouldBe Refusal.NOT_FOUND

        repeat(2) { practice.sessions.open(eva, id).getOrNull() shouldBe Unit }
        ticket(leo) shouldBe "$id Leo"
        ticket(eva) shouldBe "$id Eva"
        practice.published.map { it.first } shouldContainExactly listOf(Change.BOOKED, Change.STARTED)
        refusal(practice.bookings.cancel(leo, id)) shouldBe Refusal.WRONG_STATE
    }

    @Test
    fun `after the end nobody comes back`() {
        practice.time.advance(Duration.ofHours(2))
        practice.sessions.open(eva, id)
        refusal(practice.sessions.end(leo, id)) shouldBe Refusal.NOT_ALLOWED

        repeat(2) { practice.sessions.end(eva, id).getOrNull() shouldBe Unit }

        status shouldBe Status.ENDED
        practice.openRooms.shouldBeEmpty()
        practice.book.shouldBeEmpty()
        refusal(practice.sessions.enter(leo, id)) shouldBe Refusal.WRONG_STATE
        refusal(practice.sessions.open(eva, id)) shouldBe Refusal.WRONG_STATE
        practice.published.map { it.first } shouldContainExactly listOf(Change.BOOKED, Change.STARTED, Change.ENDED)
    }

    @Test
    fun `without the video server nothing begins, and what ends is closed later`() {
        practice.time.advance(Duration.ofHours(2))
        practice.roomsAway = true
        refusal(practice.sessions.open(eva, id)) shouldBe Refusal.ROOMS_AWAY
        status shouldBe Status.BOOKED

        practice.roomsAway = false
        practice.sessions.open(eva, id)
        practice.roomsAway = true
        practice.sessions.end(eva, id).getOrNull() shouldBe Unit
        status shouldBe Status.ENDED
        practice.sessions.tidy()
        practice.openRooms shouldContainExactly setOf(id)

        practice.roomsAway = false
        practice.sessions.tidy()
        practice.openRooms.shouldBeEmpty()
        practice.book.shouldBeEmpty()
    }

    @Test
    fun `a room that the video server forgot is made again without news`() {
        practice.time.advance(Duration.ofHours(2))
        practice.sessions.open(eva, id)
        practice.openRooms.clear()

        practice.sessions.open(eva, id).getOrNull() shouldBe Unit

        practice.openRooms shouldContainExactly setOf(id)
        practice.published.map { it.first } shouldContainExactly listOf(Change.BOOKED, Change.STARTED)
    }

    @Test
    fun `a session that ends while its room is made again leaves no room`() {
        practice.time.advance(Duration.ofHours(2))
        practice.sessions.open(eva, id)
        practice.meanwhile = { practice.sessions.end(eva, id) }

        refusal(practice.sessions.open(eva, id)) shouldBe Refusal.WRONG_STATE

        practice.openRooms.shouldBeEmpty()
        practice.book.shouldBeEmpty()
    }

    @Test
    fun `whoever leaves is out of a session that has begun`() {
        practice.time.advance(Duration.ofHours(2))
        practice.sessions.open(eva, id)
        practice.bookings.follow(practice.tenant, practice.leo.id, here = false, offering = false, practice.time.now())

        status shouldBe Status.ENDED
        practice.published.last().let { (change, by, _) -> change to by } shouldBe (Change.ENDED to null)
        refusal(practice.sessions.enter(leo, id)) shouldBe Refusal.NOT_ALLOWED
        refusal(practice.notes.answers(leo, id)) shouldBe Refusal.NOT_ALLOWED
        practice.sessions.tidy()
        practice.openRooms.shouldBeEmpty()
    }

    @Test
    fun `whoever is no professional any more neither holds sessions nor reads what clients wrote`() {
        practice.time.advance(Duration.ofHours(2))
        practice.notes.write(eva, id, text("Worried"))

        fun refusesAll(context: RequestContext) =
            listOf(
                practice.sessions.open(context, id),
                practice.sessions.end(context, id),
                practice.sessions.enter(context, id),
                practice.notes.answers(context, id),
                practice.notes.note(context, id),
                practice.notes.summary(context, id),
                practice.notes.write(context, id, text("More")),
                practice.notes.write(context, id, Summary(text("More"), true)),
            ).map { refusal(it) }.distinct() shouldBe listOf(Refusal.NOT_ALLOWED)

        refusesAll(eva.copy(permissions = emptySet()))
        // The token still says otherwise for some minutes.
        practice.bookings.follow(practice.tenant, practice.eva.id, here = true, offering = false, practice.time.now())
        status shouldBe Status.CANCELLED
        refusesAll(eva)
        practice.read.shouldBeEmpty()
    }

    @Test
    fun `a session that nobody ends is closed an hour after its time`() {
        practice.time.advance(Duration.ofHours(2))
        practice.sessions.open(eva, id)
        practice.time.advance(Duration.ofMinutes(30) + Appointment.OVERTIME)
        practice.sessions.tidy()
        status shouldBe Status.OPEN

        practice.time.advance(Duration.ofSeconds(1))
        practice.sessions.tidy()
        status shouldBe Status.ENDED
        practice.openRooms.shouldBeEmpty()
        practice.published.last().let { (change, by, _) -> change to by } shouldBe (Change.ENDED to null)
    }

    @Test
    fun `the client answers and both read it, the professional with a trace`() {
        val given = listOf(text("Nuts"), FreeText.EMPTY)
        practice.notes
            .answers(leo, id)
            .getOrNull()
            ?.map { it.second } shouldBe List(2) { FreeText.EMPTY }
        practice.notes.answer(leo, id, given).getOrNull() shouldBe Unit
        practice.read.shouldBeEmpty()

        practice.notes
            .answers(eva, id)
            .getOrNull()
            ?.map { (q, a) -> q.value to a.value } shouldBe
            listOf("Allergies?" to "Nuts", "Goal?" to "")
        practice.read shouldContainExactly listOf(traceOf("answers"))
        refusal(practice.notes.answers(ana, id)) shouldBe Refusal.NOT_FOUND
        refusal(practice.notes.answer(eva, id, given)) shouldBe Refusal.NOT_FOUND
        refusal(practice.notes.answer(leo, id, given.take(1))) shouldBe Refusal.WRONG_ANSWERS

        practice.bookings.cancel(leo, id)
        refusal(practice.notes.answer(leo, id, given)) shouldBe Refusal.WRONG_STATE
    }

    @Test
    fun `the private note stays private, the summary is seen once it is shared`() {
        practice.notes.note(eva, id).getOrNull() shouldBe FreeText.EMPTY
        practice.notes.write(eva, id, text("Worried")).getOrNull() shouldBe Unit
        practice.notes.write(eva, id, Summary(text("Drink more"), shared = false)).getOrNull() shouldBe Unit

        practice.notes.note(eva, id).getOrNull() shouldBe text("Worried")
        practice.notes.summary(eva, id).getOrNull() shouldBe Summary(text("Drink more"), shared = false)
        practice.read shouldContainExactly listOf("note", "note", "summary").map(::traceOf)
        listOf(leo, ana).forEach {
            refusal(practice.notes.note(it, id)) shouldBe Refusal.NOT_FOUND
            refusal(practice.notes.summary(it, id)) shouldBe Refusal.NOT_FOUND
            refusal(practice.notes.write(it, id, text("Mine"))) shouldBe Refusal.NOT_FOUND
            refusal(practice.notes.write(it, id, Summary(text("Mine"), true))) shouldBe Refusal.NOT_FOUND
        }

        practice.notes.write(eva, id, Summary(text("Drink more"), shared = true))
        practice.notes.write(eva, id, Summary(text("Drink water"), shared = false))
        practice.notes.summary(leo, id).getOrNull() shouldBe Summary(text("Drink water"), shared = true)
        refusal(practice.notes.summary(ana, id)) shouldBe Refusal.NOT_FOUND
        // Refused reads, and those of the client, leave no trace.
        practice.read.size shouldBe 3
    }

    @Test
    fun `without the consent of the client nothing is written, but it can be read`() {
        practice.notes.write(eva, id, text("Before"))
        practice.notes.consent(practice.leo.id, null, practice.time.now())

        refusal(practice.notes.write(eva, id, text("After"))) shouldBe Refusal.NO_CONSENT
        refusal(practice.notes.write(eva, id, Summary(text("After"), true))) shouldBe Refusal.NO_CONSENT
        refusal(practice.notes.answer(leo, id, List(2) { FreeText.EMPTY })) shouldBe Refusal.NO_CONSENT
        practice.notes.note(eva, id).getOrNull() shouldBe text("Before")

        practice.notes.consent(practice.leo.id, 1, practice.time.now())
        practice.notes.write(eva, id, text("Again")).getOrNull() shouldBe Unit
    }
}
