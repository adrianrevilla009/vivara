package io.github.adrianrevilla009.vivara.platform.errors.spring

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.Problem
import io.github.adrianrevilla009.vivara.platform.errors.ProblemMapper
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.ErrorResponse
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.net.URI

/** Renders every failure as `application/problem+json`; server errors are logged with their cause. */
@RestControllerAdvice
class ProblemExceptionHandler(
    private val mapper: ProblemMapper,
    private val translators: List<ExceptionTranslator>,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(Throwable::class)
    fun handle(
        failure: Throwable,
        request: HttpServletRequest,
    ): ResponseEntity<Map<String, Any?>> {
        val instance = URI.create(request.requestURI)
        val translated = translate(failure)
        val problem =
            when {
                translated != null -> mapper.toProblem(translated, instance)
                failure is ErrorResponse -> fromSpring(failure, instance)
                else -> mapper.toProblem(failure, instance)
            }
        if (problem.status >= HttpStatus.INTERNAL_SERVER_ERROR.value()) {
            log.error("Request failed: {} {}", request.method, problem.code, failure)
        }
        val headers = if (translated == null && failure is ErrorResponse) failure.headers else HttpHeaders.EMPTY
        return ResponseEntity
            .status(problem.status)
            .headers(headers)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem.toMembers())
    }

    private fun translate(failure: Throwable): PlatformException? =
        when (failure) {
            is PlatformException -> failure
            else -> translators.firstNotNullOfOrNull { it.translate(failure) }
        }

    /** Spring's own errors keep their status; their message may name internals, so it is not shown. */
    private fun fromSpring(
        failure: ErrorResponse,
        instance: URI,
    ): Problem {
        val code = codeFor(failure.statusCode)
        val problem = mapper.toProblem(PlatformException(code, "The request could not be handled."), instance)
        if (code != PlatformErrors.INVALID_REQUEST) return problem
        val status = failure.statusCode.value()
        return problem.copy(status = status, title = HttpStatus.resolve(status)?.reasonPhrase ?: problem.title)
    }

    private fun codeFor(status: HttpStatusCode) =
        PlatformErrors.catalog.codes
            .filter { it != PlatformErrors.IDEMPOTENCY_KEY_REUSED }
            .find { it.category.httpStatus == status.value() }
            ?: if (status.is5xxServerError) PlatformErrors.INTERNAL else PlatformErrors.INVALID_REQUEST
}

/** The JSON members in RFC 9457 order, with `code` and the extensions beside them. */
fun Problem.toMembers(): Map<String, Any?> =
    buildMap {
        put("type", type.toString())
        put("title", title)
        put("status", status)
        detail?.let { put("detail", it) }
        instance?.let { put("instance", it.toString()) }
        put("code", code)
        putAll(extensions)
    }
