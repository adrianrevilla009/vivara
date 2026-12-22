package io.github.adrianrevilla009.vivara.platform.errors.spring

import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import org.apache.tomcat.util.http.InvalidParameterException
import org.springframework.beans.TypeMismatchException
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.AuthenticationServiceException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.multipart.MultipartException

/** Gives an exception of a framework or library a platform error code, or null if it is not its own. */
fun interface ExceptionTranslator {
    fun translate(failure: Throwable): PlatformException?
}

/** Request bodies Spring MVC could not read or that break bean validation. */
class WebExceptionTranslator : ExceptionTranslator {
    override fun translate(failure: Throwable): PlatformException? =
        when (failure) {
            is MethodArgumentNotValidException -> {
                ValidationException(violations(failure))
            }

            is HttpMessageNotReadableException -> {
                PlatformException(
                    PlatformErrors.INVALID_REQUEST,
                    "The request body is missing or malformed.",
                    cause = failure,
                )
            }

            // A query or form body that cannot be read, e.g. `?=x` or a multipart request without a boundary.
            is InvalidParameterException, is MultipartException -> {
                PlatformException(
                    PlatformErrors.INVALID_REQUEST,
                    "The query or form data is malformed.",
                    cause = failure,
                )
            }

            // A path or query value of the wrong type, e.g. `limit=many`.
            is TypeMismatchException -> {
                PlatformException(
                    PlatformErrors.INVALID_REQUEST,
                    "'${failure.propertyName ?: "A parameter"}' is not valid.",
                    cause = failure,
                )
            }

            else -> {
                null
            }
        }

    private fun violations(failure: MethodArgumentNotValidException): List<FieldViolation> =
        failure.bindingResult.fieldErrors
            .map { FieldViolation(pointer(it.field), it.defaultMessage ?: "is invalid") }
            .ifEmpty { listOf(FieldViolation("", "is invalid")) }

    /** `lines[0].name` becomes the JSON Pointer `/lines/0/name`. */
    private fun pointer(field: String) = "/" + field.replace("[", "/").replace("]", "").replace(".", "/")
}

class SecurityExceptionTranslator : ExceptionTranslator {
    override fun translate(failure: Throwable): PlatformException? =
        when (failure) {
            // The token could not be checked, e.g. the identity provider is down.
            is AuthenticationServiceException -> {
                PlatformException(PlatformErrors.UNAVAILABLE, "", cause = failure)
            }

            is AuthenticationException -> {
                PlatformException(PlatformErrors.UNAUTHENTICATED, "A valid access token is required.", cause = failure)
            }

            is AccessDeniedException -> {
                PlatformException(PlatformErrors.FORBIDDEN, "You may not perform this operation.", cause = failure)
            }

            else -> {
                null
            }
        }
}
