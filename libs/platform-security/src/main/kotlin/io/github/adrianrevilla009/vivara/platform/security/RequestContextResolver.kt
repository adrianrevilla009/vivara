package io.github.adrianrevilla009.vivara.platform.security

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.core.MethodParameter
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer

/** The claim that carries the active tenant. */
const val TENANT_CLAIM = "tid"

/** The tenant and actor of a validated token, or null when either claim is missing or malformed. */
fun Jwt.toRequestContext(): RequestContext? =
    try {
        RequestContext(
            TenantId.parse(getClaimAsString(TENANT_CLAIM).orEmpty()),
            Actor.User(ActorId.parse(subject.orEmpty())),
        )
    } catch (_: IllegalArgumentException) {
        null
    }

/** Lets a controller take a [RequestContext] parameter; a token without a tenant is refused. */
class RequestContextResolver : HandlerMethodArgumentResolver {
    override fun supportsParameter(parameter: MethodParameter) = parameter.parameterType == RequestContext::class.java

    override fun resolveArgument(
        parameter: MethodParameter,
        mavContainer: ModelAndViewContainer?,
        webRequest: NativeWebRequest,
        binderFactory: WebDataBinderFactory?,
    ): RequestContext {
        val token = SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken
        return token?.token?.toRequestContext() ?: throw AccessDeniedException("The token names no tenant")
    }
}
