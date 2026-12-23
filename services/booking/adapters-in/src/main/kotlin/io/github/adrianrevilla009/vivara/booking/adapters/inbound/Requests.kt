package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.Refusal
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome

private fun conflict(name: String) = ErrorCode("booking", name, ErrorCategory.CONFLICT)

/** Refusals clients tell apart, each with what a person reads. */
private val PROBLEMS: Map<Refusal, Pair<ErrorCode, String>> =
    mapOf(
        Refusal.NOT_ALLOWED to (PlatformErrors.FORBIDDEN to "You may not do this in this tenant."),
        Refusal.NOT_FOUND to (PlatformErrors.NOT_FOUND to "There is no such resource."),
        Refusal.KEY_REUSED to
            (
                PlatformErrors.IDEMPOTENCY_KEY_REUSED to
                    "This Idempotency-Key was already used for a different request."
            ),
        Refusal.CLASH to (conflict("clash") to "The room or the instructor has another class then."),
        Refusal.DAY_CLOSED to (conflict("day-closed") to "The location is closed that day."),
        Refusal.LIMIT_REACHED to (conflict("limit-reached") to "A tenant cannot have more of these."),
        Refusal.NOT_OPEN_YET to (conflict("not-open-yet") to "Booking has not opened yet."),
        Refusal.STARTED to (conflict("started") to "The class has begun or is over."),
        Refusal.CLASS_CANCELLED to (conflict("class-cancelled") to "The class does not take place."),
        Refusal.ALREADY_BOOKED to (conflict("already-booked") to "This person has booked the class already."),
        Refusal.FULL to (conflict("full") to "The class is full."),
        Refusal.TOO_MANY_BOOKINGS to (conflict("too-many-bookings") to "Too many classes are booked ahead."),
        Refusal.BARRED to
            (conflict("barred") to "Too many classes were missed or cancelled late in the last 30 days."),
        Refusal.TOO_EARLY to (conflict("too-early") to "People are checked in from two hours before the class."),
        Refusal.ALREADY_THERE to (conflict("already-checked-in") to "This person is checked in already."),
        Refusal.WRONG_STATE to (conflict("wrong-state") to "This is not possible any more, or not yet."),
    )

internal fun <T> Outcome<Refusal, T>.orRefuse(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw problem(error)
    }

private fun problem(refusal: Refusal): Exception =
    when (refusal) {
        Refusal.NO_SUCH_ROOM -> {
            violation("/roomId", "is no room of this tenant")
        }

        Refusal.NO_SUCH_TYPE -> {
            violation("/typeId", "is no type of class of this tenant")
        }

        Refusal.NOT_A_MEMBER -> {
            violation("/personId", "has left this tenant")
        }

        else -> {
            val (code, detail) = PROBLEMS.getValue(refusal)
            PlatformException(code, detail)
        }
    }

internal fun violation(
    pointer: String,
    message: String,
) = ValidationException(listOf(FieldViolation(pointer, message)))

/** The value a field of the body stands for, or a problem that points at the field. */
internal fun <T : Any, R : Any> T?.field(
    pointer: String,
    read: (T) -> R?,
): R = this?.let { runCatching { read(it) }.getOrNull() } ?: throw violation(pointer, "is missing or not valid")

/** Null when it is not given. */
internal fun <T : Any, R : Any> T?.optional(
    pointer: String,
    read: (T) -> R?,
): R? = this?.field(pointer, read)

/** Parameters outside the body are 400s: the request itself is malformed. */
internal fun <T : Any> parsed(
    parameter: String,
    parse: () -> T,
): T =
    runCatching(parse).getOrElse {
        throw PlatformException(PlatformErrors.INVALID_REQUEST, "'$parameter' is not valid.", cause = it)
    }

internal fun key(text: String) = parsed("Idempotency-Key") { IdempotencyKey(text) }

/** What a created resource answers. */
data class Created(
    val id: String,
)
