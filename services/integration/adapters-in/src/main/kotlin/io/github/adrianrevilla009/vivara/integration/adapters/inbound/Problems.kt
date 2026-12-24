package io.github.adrianrevilla009.vivara.integration.adapters.inbound

import io.github.adrianrevilla009.vivara.integration.application.Refusal
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome

private val TOO_MANY = ErrorCode("integration", "too-many", ErrorCategory.CONFLICT)
private val IS_OFF = ErrorCode("integration", "webhook-off", ErrorCategory.CONFLICT)

internal fun <T> Outcome<Refusal, T>.orRefuse(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw problem(error)
    }

private fun problem(refusal: Refusal): PlatformException =
    when (refusal) {
        Refusal.NOT_ALLOWED -> PlatformErrors.FORBIDDEN saying "You may not do this."
        Refusal.NOT_FOUND -> PlatformErrors.NOT_FOUND saying "There is nothing like this."
        Refusal.KEY_REUSED -> PlatformErrors.IDEMPOTENCY_KEY_REUSED saying "This key was used for another request."
        Refusal.TOO_MANY -> TOO_MANY saying "There are as many of these as there can be."
        Refusal.IS_OFF -> IS_OFF saying "The webhook is switched off. Switch it on first."
        Refusal.NOT_SECURE -> violation("/url", "must begin with https:// and have no other port")
    }

private infix fun ErrorCode.saying(detail: String) = PlatformException(this, detail)

internal fun violation(
    pointer: String,
    message: String,
) = ValidationException(listOf(FieldViolation(pointer, message)))

/** Fields of the body are 422s: the request was understood. */
internal fun <T : Any> field(
    pointer: String,
    message: String,
    read: () -> T?,
): T {
    val result = runCatching(read)
    return result.getOrNull()
        ?: throw violation(pointer, message).apply { result.exceptionOrNull()?.let(::addSuppressed) }
}

/** Parameters outside the body are 400s: the request itself is malformed. */
internal fun <T : Any> parsed(
    parameter: String,
    parse: () -> T,
): T =
    try {
        parse()
    } catch (failure: IllegalArgumentException) {
        throw PlatformException(PlatformErrors.INVALID_REQUEST, "'$parameter' is not valid.", cause = failure)
    }
