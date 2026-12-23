package io.github.adrianrevilla009.vivara.billing.adapters.inbound

import io.github.adrianrevilla009.vivara.billing.application.Refusal
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome

private fun conflict(name: String) = ErrorCode("billing", name, ErrorCategory.CONFLICT)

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
        Refusal.LIMIT_REACHED to (conflict("limit-reached") to "A tenant cannot sell more at a time."),
        Refusal.CANNOT_SELL to (conflict("cannot-sell") to "The tenant has no account that takes money yet."),
        Refusal.ARCHIVED to (conflict("archived") to "This is not sold any more."),
        Refusal.ALREADY_MEMBER to (conflict("already-member") to "You have this membership already."),
        Refusal.SAME_PLAN to (conflict("same-plan") to "The tenant has this plan already."),
        Refusal.NOT_REFUNDABLE to (conflict("not-refundable") to "This purchase cannot be paid back."),
        Refusal.PROVIDER_AWAY to
            (
                ErrorCode("billing", "provider-away", ErrorCategory.UNAVAILABLE) to
                    "The payment provider does not answer. Try again in a moment."
            ),
    )

internal fun <T> Outcome<Refusal, T>.orRefuse(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw problem(error)
    }

internal fun problem(refusal: Refusal): PlatformException {
    val (code, detail) = PROBLEMS.getValue(refusal)
    return PlatformException(code, detail)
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

/** Where to go on; null when there is nothing left to do. */
data class PageBody(
    val url: String?,
)
