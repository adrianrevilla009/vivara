package io.github.adrianrevilla009.vivara.foodcatalog.adapters.inbound

import io.github.adrianrevilla009.vivara.foodcatalog.application.Refusal
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome

private val LIMIT_REACHED = ErrorCode("food-catalog", "limit-reached", ErrorCategory.CONFLICT)

internal fun Food?.orNotFound(): FoodResponse = this?.toResponse() ?: throw problem(Refusal.NOT_FOUND)

internal fun <T> Outcome<Refusal, T>.orRefuse(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw problem(error)
    }

private fun problem(reason: Refusal) =
    when (reason) {
        Refusal.NOT_ALLOWED -> {
            PlatformException(PlatformErrors.FORBIDDEN, "You may not change this food.")
        }

        Refusal.NOT_FOUND -> {
            PlatformException(PlatformErrors.NOT_FOUND, "There is no such food.")
        }

        Refusal.LIMIT_REACHED -> {
            PlatformException(LIMIT_REACHED, "You have as many foods of your own as one person can have.")
        }

        Refusal.KEY_REUSED -> {
            PlatformException(
                PlatformErrors.IDEMPOTENCY_KEY_REUSED,
                "This Idempotency-Key was already used for a different request.",
            )
        }
    }

/** Parameters outside the body are 400s: the request itself is malformed. */
internal fun <T : Any> T?.orInvalid(
    parameter: String,
    cause: Throwable? = null,
): T = this ?: throw PlatformException(PlatformErrors.INVALID_REQUEST, "'$parameter' is not valid.", cause = cause)

internal fun <T : Any> parsed(
    parameter: String,
    parse: () -> T,
): T {
    val result = runCatching(parse)
    return result.getOrNull().orInvalid(parameter, result.exceptionOrNull())
}
