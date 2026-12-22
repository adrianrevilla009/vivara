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
private val TOO_MANY = ErrorCode("nutrition", "too-many-recipes", ErrorCategory.CONFLICT)

internal fun <T> Outcome<Refusal, T>.orRefuse(
    what: String = "entry",
    /** Where the request names its foods, when that is a list. */
    foods: String? = null,
): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw problem(error, what, foods)
    }

private fun problem(
    refusal: Refusal,
    what: String,
    foods: String?,
): Exception =
    when (refusal) {
        Refusal.NO_CONSENT -> {
            PlatformException(CONSENT_NEEDED, "The diary needs your consent to keep data about your health.")
        }

        Refusal.NOT_FOUND -> {
            PlatformException(PlatformErrors.NOT_FOUND, "There is no such $what for you.")
        }

        Refusal.NOT_ALLOWED -> {
            PlatformException(PlatformErrors.FORBIDDEN, "Only staff who manage foods share a $what.")
        }

        Refusal.FOOD_NOT_FOUND -> {
            violation(foods ?: "/food/id", "is no food you can see")
        }

        Refusal.RECIPE_NOT_FOUND -> {
            violation("/recipe/id", "is no recipe you can see")
        }

        Refusal.NO_SUCH_SERVING -> {
            violation(foods ?: "/food/servings/label", "is no serving of this food")
        }

        Refusal.LIMIT_REACHED -> {
            PlatformException(TOO_MANY, "One person cannot keep more recipes than this.")
        }

        Refusal.WRONG_AMOUNT -> {
            violation("", "has an amount that does not fit this $what")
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
