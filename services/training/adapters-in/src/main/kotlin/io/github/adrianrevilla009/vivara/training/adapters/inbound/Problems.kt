package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.training.application.Refusal

private val CONSENT_NEEDED = ErrorCode("training", "consent-needed", ErrorCategory.FORBIDDEN)
private val TOO_MANY = ErrorCode("training", "too-many", ErrorCategory.CONFLICT)
private val UNREADABLE_FILE = ErrorCode("training", "unreadable-file", ErrorCategory.VALIDATION)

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

        Refusal.NO_CONSENT -> {
            CONSENT_NEEDED saying "This needs your consent to keep data about your health."
        }

        Refusal.TOO_MANY -> {
            TOO_MANY saying "There are as many of these as there can be."
        }

        Refusal.UNKNOWN_EXERCISE -> {
            violation("", "names an exercise that does not exist")
        }

        Refusal.INCOMPLETE_SET -> {
            violation("/sets", "leaves out what counts in an exercise")
        }

        Refusal.IN_THE_FUTURE -> {
            violation("/on", "is a day that has not come yet")
        }

        Refusal.NOT_A_MEMBER -> {
            violation("/personId", "names nobody of the tenant")
        }

        Refusal.WRONG_SCORE -> {
            violation("/value", "is missing, or the splits do not fit")
        }

        Refusal.NO_NAME -> {
            violation("/name", "is needed to be seen")
        }

        Refusal.WRONG_FIGURE -> {
            violation("/value", "is no figure of a body")
        }

        Refusal.UNREADABLE_FILE -> {
            UNREADABLE_FILE saying
                "This is no export of Apple Health, FIT or GPX file, or it is broken."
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

/** A constant by its name, as the contract writes it. */
internal inline fun <reified T : Enum<T>> String?.constant(pointer: String): T =
    enumValues<T>().find { it.name == this }.orWrong(pointer)

/** For limits that the domain checks by itself. */
internal fun <T : Any> within(
    pointer: String,
    make: () -> T,
): T =
    try {
        make()
    } catch (failure: IllegalArgumentException) {
        throw violation(pointer, "is out of range").apply { addSuppressed(failure) }
    }
