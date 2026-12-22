package io.github.adrianrevilla009.vivara.platform.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.MDC
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.web.filter.OncePerRequestFilter

/** Puts the tenant of the request in the log context as `tenant_id`. */
class TenantLoggingFilter : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val token = SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken
        val tenant = token?.token?.toRequestContext()?.tenantId
        if (tenant == null) {
            filterChain.doFilter(request, response)
        } else {
            MDC.putCloseable(MDC_KEY, tenant.toString()).use { filterChain.doFilter(request, response) }
        }
    }

    companion object {
        const val MDC_KEY = "tenant_id"
    }
}
