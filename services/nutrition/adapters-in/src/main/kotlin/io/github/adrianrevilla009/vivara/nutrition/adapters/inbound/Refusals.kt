package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.application.Refusal
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome

private val CONSENT_NEEDED = ErrorCode("nutrition", "consent-needed", ErrorCategory.FORBIDDEN)
private val DAY_FULL = ErrorCode("nutrition", "day-full", ErrorCategory.CONFLICT)

internal fun <T> Outcome<Refusal, T>.orRefuse(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw problem(error)
    }

private fun problem(refusal: Refusal): Exception =
    when (refusal) {
        Refusal.NO_CONSENT -> {
            PlatformException(CONSENT_NEEDED, "The diary needs your consent to keep data about your health.")
        }

        Refusal.NOT_FOUND -> {
            PlatformException(PlatformErrors.NOT_FOUND, "There is no such entry in your diary.")
        }

        Refusal.FOOD_NOT_FOUND -> {
            violation("/food/id", "is no food you can see")
        }

        Refusal.NO_SUCH_SERVING -> {
            violation("/food/servings/label", "is no serving of this food")
        }

        Refusal.WRONG_AMOUNT -> {
            violation("", "has an amount that does not fit this entry")
        }

        Refusal.DAY_FULL -> {
            PlatformException(DAY_FULL, "A day holds no more entries than this.")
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
