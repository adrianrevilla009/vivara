package io.github.adrianrevilla009.vivara.notification.adapters.inbound

import io.github.adrianrevilla009.vivara.notification.application.Refusal
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome

private fun conflict(name: String) = ErrorCode("notification", name, ErrorCategory.CONFLICT)

internal fun <T> Outcome<Refusal, T>.orRefuse(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw problem(error)
    }

private fun problem(refusal: Refusal) =
    when (refusal) {
        Refusal.NOT_FOUND -> {
            PlatformException(PlatformErrors.NOT_FOUND, "There is no such resource.")
        }

        Refusal.UNKNOWN_PERSON -> {
            PlatformException(conflict("unknown-contact"), "Send the contact first (PUT /v1/me/contact).")
        }

        Refusal.TOO_MANY -> {
            PlatformException(conflict("too-many-browsers"), "Messages go to at most ten browsers.")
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
