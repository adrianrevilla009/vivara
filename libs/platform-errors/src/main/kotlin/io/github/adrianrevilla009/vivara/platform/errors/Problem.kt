package io.github.adrianrevilla009.vivara.platform.errors

import java.net.URI

/**
 * An RFC 9457 problem detail, the body of every error response
 * (`application/problem+json`). `code` and any extension members sit beside
 * the standard members when serialized.
 */
data class Problem(
    val type: URI,
    val title: String,
    val status: Int,
    val detail: String?,
    val instance: URI?,
    val code: String,
    val extensions: Map<String, Any?> = emptyMap(),
) {
    init {
        requireValidExtensions(extensions)
    }

    companion object {
        const val MEDIA_TYPE = "application/problem+json"
    }
}

/**
 * Turns failures into [Problem]s. [typeBase] is where problem types are
 * documented, e.g. `https://example.org/problems/`; each code's value is
 * appended to it.
 */
class ProblemMapper(
    private val typeBase: URI,
) {
    init {
        require(typeBase.toString().endsWith("/")) { "typeBase must end with '/'" }
    }

    fun toProblem(
        failure: Throwable,
        instance: URI? = null,
    ): Problem =
        when (failure) {
            is PlatformException -> fromPlatformException(failure, instance)
            else -> internal(instance)
        }

    /**
     * Internal codes collapse to `platform.internal` (the specific code is for
     * logs and traces), and unavailability gets a generic detail, because its
     * cause usually names infrastructure.
     */
    private fun fromPlatformException(
        failure: PlatformException,
        instance: URI?,
    ): Problem =
        when (failure.code.category) {
            ErrorCategory.INTERNAL -> internal(instance)
            ErrorCategory.UNAVAILABLE -> problem(failure.code, UNAVAILABLE_DETAIL, instance, emptyMap())
            else -> problem(failure.code, failure.detail, instance, failure.extensions)
        }

    /** Unexpected failures never reveal their message to clients. */
    private fun internal(instance: URI?): Problem =
        problem(PlatformErrors.INTERNAL, INTERNAL_DETAIL, instance, emptyMap())

    private fun problem(
        code: ErrorCode,
        detail: String,
        instance: URI?,
        extensions: Map<String, Any?>,
    ): Problem =
        Problem(
            type = typeBase.resolve(code.value),
            title = code.category.title,
            status = code.category.httpStatus,
            detail = detail,
            instance = instance,
            code = code.value,
            extensions = extensions,
        )

    companion object {
        const val INTERNAL_DETAIL = "An unexpected error occurred. Quote the trace id when reporting it."
        const val UNAVAILABLE_DETAIL = "The service is temporarily unavailable. Retry later."
    }
}
