package io.github.adrianrevilla009.vivara.chat.adapters.inbound

import io.github.adrianrevilla009.vivara.chat.application.Refusal
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome

private fun conflict(name: String) = ErrorCode("chat", name, ErrorCategory.CONFLICT)

private val TOO_FAST = ErrorCode("chat", "too-fast", ErrorCategory.RATE_LIMITED)

internal fun <T> Outcome<Refusal, T>.orRefuse(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw problem(error)
    }

internal fun problem(refusal: Refusal): PlatformException =
    when (refusal) {
        Refusal.NOT_ALLOWED -> {
            PlatformErrors.FORBIDDEN saying "You may not do this."
        }

        Refusal.NOT_FOUND -> {
            PlatformErrors.NOT_FOUND saying "There is nothing like this for you."
        }

        Refusal.KEY_REUSED -> {
            PlatformErrors.IDEMPOTENCY_KEY_REUSED saying "This key was used for something else."
        }

        Refusal.NOT_A_MEMBER -> {
            violation("", "names nobody else of the tenant")
        }

        Refusal.NO_NAME -> {
            violation("/name", "is needed for somebody who has not introduced themselves")
        }

        Refusal.NOT_A_GROUP -> {
            conflict("not-a-group") saying "Two people stay two. Begin a group instead."
        }

        Refusal.FULL -> {
            conflict("full") saying "The group has as many members as it can have."
        }

        Refusal.NOBODY_THERE -> {
            conflict("nobody-there") saying "Nobody is left who could read this."
        }

        Refusal.ALREADY_DECIDED -> {
            conflict("already-decided") saying "Somebody else decided otherwise."
        }

        Refusal.TOO_FAST -> {
            TOO_FAST saying "You wrote a lot. Wait a minute."
        }

        Refusal.TOO_MANY_REPORTS -> {
            conflict("too-many-reports") saying "Your other reports have to be decided first."
        }
    }

internal infix fun ErrorCode.saying(detail: String) = PlatformException(this, detail)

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
