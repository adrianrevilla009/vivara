package io.github.adrianrevilla009.vivara.platform.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerInterceptor

/**
 * Lets programs with a key of a tenant call an operation. Without it they are refused, whatever their key allows:
 * most operations are about the person who signed in, and behind a key there is none. The operation of the contract
 * says the same with `x-api-key: true`.
 */
@Target(AnnotationTarget.FUNCTION)
annotation class OpenToKeys

internal class KeyInterceptor : HandlerInterceptor {
    override fun preHandle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any,
    ): Boolean {
        val login = SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken
        val isOpen = (handler as? HandlerMethod)?.hasMethodAnnotation(OpenToKeys::class.java) == true
        if (login?.token?.isOfKey == true && !isOpen) throw AccessDeniedException("Not for keys")
        return true
    }
}
