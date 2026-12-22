package io.github.adrianrevilla009.vivara.platform.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.AuthenticationServiceException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.servlet.HandlerExceptionResolver

/** Hands security failures to the MVC exception handlers, with a plain status if none of them answers. */
internal class SecurityFailures(
    private val errors: HandlerExceptionResolver,
) {
    fun noToken(
        request: HttpServletRequest,
        response: HttpServletResponse,
        failure: AuthenticationException,
    ) {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
        answer(request, response, failure, HttpStatus.UNAUTHORIZED)
    }

    fun badToken(
        request: HttpServletRequest,
        response: HttpServletResponse,
        failure: AuthenticationException,
    ) {
        if (failure is AuthenticationServiceException) {
            answer(request, response, failure, HttpStatus.SERVICE_UNAVAILABLE)
        } else {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"")
            answer(request, response, failure, HttpStatus.UNAUTHORIZED)
        }
    }

    fun denied(
        request: HttpServletRequest,
        response: HttpServletResponse,
        failure: AccessDeniedException,
    ) = answer(request, response, failure, HttpStatus.FORBIDDEN)

    private fun answer(
        request: HttpServletRequest,
        response: HttpServletResponse,
        failure: Exception,
        fallback: HttpStatus,
    ) {
        // Without an answer the response would be an empty 200.
        if (errors.resolveException(request, response, null, failure) == null) {
            response.sendError(fallback.value())
        }
    }
}
