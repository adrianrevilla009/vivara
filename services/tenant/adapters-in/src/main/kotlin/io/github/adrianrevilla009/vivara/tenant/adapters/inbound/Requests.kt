package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal

private const val NS = "tenant"

/** Codes clients branch on, one for each reason they can act upon. */
object TenantErrors {
    val ALREADY_MEMBER = ErrorCode(NS, "already-member", ErrorCategory.CONFLICT)
    val LIMIT_REACHED = ErrorCode(NS, "limit-reached", ErrorCategory.CONFLICT)
    val LAST_ADMIN = ErrorCode(NS, "last-admin", ErrorCategory.CONFLICT)
    val HAS_ADMIN = ErrorCode(NS, "has-admin", ErrorCategory.CONFLICT)
    val TOO_MANY_INVITATIONS = ErrorCode(NS, "too-many-invitations", ErrorCategory.CONFLICT)
    val INVITATION_INVALID = ErrorCode(NS, "invitation-invalid", ErrorCategory.NOT_FOUND)
    val EMAIL_MISMATCH = ErrorCode(NS, "email-mismatch", ErrorCategory.FORBIDDEN)
}

internal fun <T> Outcome<Refusal, T>.orRefuse(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> refuse(error)
    }

internal fun refuse(reason: Refusal): Nothing {
    val (code, detail) =
        when (reason) {
            Refusal.NOT_ALLOWED -> {
                PlatformErrors.FORBIDDEN to "You may not do this in this tenant."
            }

            Refusal.NOT_FOUND -> {
                PlatformErrors.NOT_FOUND to "There is no such resource."
            }

            Refusal.KEY_REUSED -> {
                PlatformErrors.IDEMPOTENCY_KEY_REUSED to
                    "This Idempotency-Key was already used for a different request."
            }

            Refusal.ALREADY_MEMBER -> {
                TenantErrors.ALREADY_MEMBER to "This person is a member already."
            }

            Refusal.LIMIT_REACHED -> {
                TenantErrors.LIMIT_REACHED to "The tenant's plan has no room for more people."
            }

            Refusal.LAST_ADMIN -> {
                TenantErrors.LAST_ADMIN to "A tenant needs at least one admin."
            }

            Refusal.HAS_ADMIN -> {
                TenantErrors.HAS_ADMIN to "This tenant has an admin, who can invite others."
            }

            Refusal.TOO_MANY_INVITATIONS -> {
                TenantErrors.TOO_MANY_INVITATIONS to
                    "Too many invitations are open or were sent today. Revoke some, or wait a day."
            }

            Refusal.INVITATION_INVALID -> {
                TenantErrors.INVITATION_INVALID to "This invitation does not exist, has expired or was used."
            }

            Refusal.EMAIL_MISMATCH -> {
                TenantErrors.EMAIL_MISMATCH to "Sign in with the address that was invited, and verify it first."
            }
        }
    throw PlatformException(code, detail)
}

/** The converted field, or a validation problem that points at it. */
internal fun <T : Any> field(
    pointer: String,
    value: T?,
): T = value ?: throw ValidationException(listOf(FieldViolation(pointer, "is missing or not valid")))

internal inline fun <reified E : Enum<E>> enumOf(name: String?): E? = enumValues<E>().find { it.name == name }

/** Parameters outside the body are 400s: the request itself is malformed. */
internal fun <T> parsed(
    parameter: String,
    parse: () -> T,
): T =
    try {
        parse()
    } catch (failure: IllegalArgumentException) {
        throw PlatformException(PlatformErrors.INVALID_REQUEST, "'$parameter' is not valid.", cause = failure)
    }

internal fun pageSize(limit: Int?): PageSize = limit?.let { parsed("limit") { PageSize(it) } } ?: PageSize.DEFAULT
