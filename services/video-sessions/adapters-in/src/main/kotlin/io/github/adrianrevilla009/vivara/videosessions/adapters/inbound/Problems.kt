package io.github.adrianrevilla009.vivara.videosessions.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.videosessions.application.Refusal

private fun conflict(name: String) = ErrorCode("video-sessions", name, ErrorCategory.CONFLICT)

private val CONSENT_NEEDED = ErrorCode("video-sessions", "consent-needed", ErrorCategory.FORBIDDEN)
private val ROOMS_AWAY = ErrorCode("video-sessions", "rooms-away", ErrorCategory.UNAVAILABLE)

internal fun <T> Outcome<Refusal, T>.orRefuse(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw problem(error)
    }

@Suppress("CyclomaticComplexMethod") // one line per refusal
internal fun problem(refusal: Refusal): PlatformException =
    when (refusal) {
        Refusal.NOT_ALLOWED -> {
            PlatformErrors.FORBIDDEN saying "You may not do this."
        }

        Refusal.NOT_FOUND -> {
            PlatformErrors.NOT_FOUND saying "There is nothing like this for you."
        }

        Refusal.KEY_REUSED -> {
            PlatformErrors.IDEMPOTENCY_KEY_REUSED saying "This key was used for another request."
        }

        Refusal.SLOT_TAKEN -> {
            conflict("slot-taken") saying "This time is not free any more."
        }

        Refusal.TOO_MANY -> {
            conflict("too-many") saying "You have as many appointments as you can have, or made too many today."
        }

        Refusal.NOT_A_MEMBER -> {
            violation("", "names nobody else of the tenant")
        }

        Refusal.WRONG_TIME -> {
            violation("/startsAt", "is not within the next four weeks")
        }

        Refusal.TOO_EARLY -> {
            conflict("too-early") saying "The room opens 15 minutes before the start."
        }

        Refusal.TOO_LATE -> {
            conflict("too-late") saying "The time for this is over."
        }

        Refusal.WRONG_STATE -> {
            conflict("wrong-state") saying "The appointment has begun, ended or was cancelled."
        }

        Refusal.NO_CONSENT -> {
            CONSENT_NEEDED saying
                "This needs the client's consent to keep data about their health."
        }

        Refusal.WRONG_ANSWERS -> {
            violation("/answers", "needs one answer for each question")
        }

        Refusal.ROOMS_AWAY -> {
            ROOMS_AWAY saying "The video server does not answer. Try again in a moment."
        }
    }

private infix fun ErrorCode.saying(detail: String) = PlatformException(this, detail)

internal fun <T : Any> T?.orWrong(
    pointer: String,
    message: String = "is missing or not valid",
): T = this ?: throw violation(pointer, message)

internal fun violation(
    pointer: String,
    message: String,
) = ValidationException(listOf(FieldViolation(pointer, message)))

/** Parameters outside the body are 400s: the request itself is malformed. */
internal fun <T : Any> parsed(
    parameter: String,
    parse: () -> T?,
): T {
    val result = runCatching(parse)
    return result.getOrNull() ?: throw PlatformException(
        PlatformErrors.INVALID_REQUEST,
        "'$parameter' is not valid.",
        cause = result.exceptionOrNull(),
    )
}
