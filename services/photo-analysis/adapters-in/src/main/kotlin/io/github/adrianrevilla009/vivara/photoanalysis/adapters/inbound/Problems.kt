package io.github.adrianrevilla009.vivara.photoanalysis.adapters.inbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.Refusal
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome

private val CONSENT_NEEDED = ErrorCode("photo-analysis", "consent-needed", ErrorCategory.FORBIDDEN)
private val NOT_READ = ErrorCode("photo-analysis", "not-read", ErrorCategory.CONFLICT)
private val SPENT_TODAY = ErrorCode("photo-analysis", "spent-today", ErrorCategory.RATE_LIMITED)
private val SPENT_THIS_MONTH = ErrorCode("photo-analysis", "spent-this-month", ErrorCategory.RATE_LIMITED)

internal fun <T> Outcome<Refusal, T>.orRefuse(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw problem(error)
    }

internal fun problem(refusal: Refusal): PlatformException =
    when (refusal) {
        Refusal.NO_CONSENT -> {
            PlatformException(CONSENT_NEEDED, "This needs your consent to keep data about your health.")
        }

        Refusal.NO_PHOTO -> {
            violation("", "is no JPEG or PNG photo of a size we can read")
        }

        Refusal.NOT_FOUND -> {
            PlatformException(PlatformErrors.NOT_FOUND, "There is no such analysis for you.")
        }

        Refusal.NOT_READ -> {
            PlatformException(NOT_READ, "Nothing was read yet.")
        }

        Refusal.WRONG_CANDIDATE -> {
            violation("/eaten", "names a candidate that does not exist")
        }

        Refusal.SPENT_TODAY -> {
            PlatformException(SPENT_TODAY, "You asked as often as you can in a day.")
        }

        Refusal.SPENT_THIS_MONTH -> {
            PlatformException(SPENT_THIS_MONTH, "Your centre asked as often as its plan allows in a month.")
        }

        Refusal.KEY_REUSED -> {
            PlatformException(
                PlatformErrors.IDEMPOTENCY_KEY_REUSED,
                "This Idempotency-Key was already used for a different request.",
            )
        }
    }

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
