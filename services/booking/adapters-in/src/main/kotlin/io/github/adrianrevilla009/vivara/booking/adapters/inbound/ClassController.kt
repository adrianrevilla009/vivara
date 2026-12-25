package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.BookClasses
import io.github.adrianrevilla009.vivara.booking.application.RunClasses
import io.github.adrianrevilla009.vivara.booking.application.TimetableEntry
import io.github.adrianrevilla009.vivara.booking.domain.Booking
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.CheckInCode
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.security.OpenToKeys
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

data class MyBookingMessage(
    val id: String,
    val status: String,
    val code: String,
    val freeUntil: Instant,
)

data class ClassMessage(
    val id: String,
    val name: String,
    val place: String,
    val timeZone: String,
    val instructor: String?,
    val startsAt: Instant,
    val endsAt: Instant,
    val opensAt: Instant,
    val status: String,
    val capacity: Int,
    val taken: Int,
    val waiting: Int,
    val waitlist: Int,
    val credits: Int,
    val booking: MyBookingMessage?,
)

data class ListedBookingMessage(
    val id: String,
    val personId: String,
    val status: String,
    val bookedAt: Instant,
)

data class AddPersonRequest(
    val personId: String?,
)

data class CheckInRequest(
    val code: String?,
)

data class CheckedIn(
    val bookingId: String,
    val personId: String,
    val classId: String,
)

/** Implements classes and bookings of `contracts/openapi/booking/v1.yaml`. */
@RestController
@Suppress("TooManyFunctions") // one per operation of the contract
class ClassController(
    private val book: BookClasses,
    private val run: RunClasses,
) {
    @OpenToKeys
    @GetMapping("/v1/classes")
    fun timetable(
        context: RequestContext,
        @RequestParam from: String,
        @RequestParam to: String,
    ): Items<ClassMessage> {
        val start = parsed("from") { instant(from) }
        val end =
            parsed("to") {
                instant(to).also {
                    require(it > start && Duration.between(start, it) <= LONGEST_PERIOD) { "Ask for 1 to 31 days" }
                }
            }
        return Items(book.timetable(context, start, end).map { it.toMessage() })
    }

    @OpenToKeys
    @GetMapping("/v1/classes/{id}")
    fun find(
        context: RequestContext,
        @PathVariable id: String,
    ) = book.session(context, sessionId(id)).orRefuse().toMessage()

    @PostMapping("/v1/classes/{id}/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    fun book(
        context: RequestContext,
        @PathVariable id: String,
        @RequestHeader("Idempotency-Key") key: String,
    ) = Created("${book.book(context, key(key), sessionId(id)).orRefuse()}")

    @GetMapping("/v1/bookings")
    fun mine(context: RequestContext) = Items(book.mine(context).map { it.toMessage() })

    @DeleteMapping("/v1/bookings/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun cancel(
        context: RequestContext,
        @PathVariable id: String,
    ) = book.cancel(context, bookingId(id)).orRefuse()

    @GetMapping("/v1/bookings/calendar", produces = ["text/calendar"])
    fun calendar(context: RequestContext) = calendarOf(book.mine(context), Instant.now())

    @OpenToKeys
    @GetMapping("/v1/classes/{id}/list")
    fun list(
        context: RequestContext,
        @PathVariable id: String,
    ) = Items(
        run
            .list(context, sessionId(id))
            .orRefuse()
            .bookings
            .map { it.toListed() },
    )

    @OpenToKeys
    @PostMapping("/v1/classes/{id}/list")
    @ResponseStatus(HttpStatus.CREATED)
    fun add(
        context: RequestContext,
        @PathVariable id: String,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: AddPersonRequest,
    ): Created {
        val person = request.personId.field("/personId", ActorId::parse)
        return Created("${run.add(context, key(key), sessionId(id), person).orRefuse()}")
    }

    @OpenToKeys
    @DeleteMapping("/v1/list-entries/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable id: String,
    ) = run.remove(context, bookingId(id)).orRefuse()

    @OpenToKeys
    @PostMapping("/v1/list-entries/{id}/attendance")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun attend(
        context: RequestContext,
        @PathVariable id: String,
    ) = run.attend(context, bookingId(id)).orRefuse()

    @OpenToKeys
    @PostMapping("/v1/check-ins")
    fun checkIn(
        context: RequestContext,
        @RequestBody request: CheckInRequest,
    ): CheckedIn {
        val booking = run.checkIn(context, request.code.field("/code", CheckInCode::parse)).orRefuse()
        return CheckedIn("${booking.id}", "${booking.person}", "${booking.session}")
    }

    @OpenToKeys
    @PostMapping("/v1/classes/{id}/completion")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun complete(
        context: RequestContext,
        @PathVariable id: String,
    ) = run.complete(context, sessionId(id)).orRefuse()

    @OpenToKeys
    @PostMapping("/v1/classes/{id}/cancellation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun callOff(
        context: RequestContext,
        @PathVariable id: String,
    ) = run.callOff(context, sessionId(id)).orRefuse()

    private fun sessionId(text: String) = parsed("id") { SessionId.parse(text) }

    private fun bookingId(text: String) = parsed("id") { BookingId.parse(text) }

    private fun instant(text: String): Instant = OffsetDateTime.parse(text).toInstant()

    private companion object {
        val LONGEST_PERIOD: Duration = Duration.ofDays(31)
    }
}

private fun TimetableEntry.toMessage() =
    ClassMessage(
        id = "${session.id}",
        name = "${session.name}",
        place = "${session.place}",
        timeZone = session.zone.id,
        instructor = session.instructor?.name?.toString(),
        startsAt = session.startsAt,
        endsAt = session.endsAt,
        opensAt = session.rules.opensAt(session.startsAt),
        status = session.status.name,
        capacity = session.capacity.value,
        taken = taken,
        waiting = waiting,
        waitlist = session.rules.waitlist,
        credits = session.rules.credits,
        booking = mine?.let { MyBookingMessage("${it.id}", it.status.name, it.code.spoken, it.freeUntil) },
    )

/** Without the code: it is the person's proof that they booked. */
private fun Booking.toListed() = ListedBookingMessage("$id", "$person", status.name, bookedAt)
