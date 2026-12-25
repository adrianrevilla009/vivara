package io.github.adrianrevilla009.vivara.platform.security

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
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

/** The claim that carries what the person may do in the active tenant. */
const val PERMISSIONS_CLAIM = "perms"

/** The claim that only the token of a tenant's key has: the tenant it acts for. */
const val KEY_CLAIM = "key_of"

/** The claim that says which key it is. The subject is only an account that Keycloak made for it. */
const val KEY_ID_CLAIM = "key_id"

internal val Jwt.isOfKey: Boolean get() = hasClaim(KEY_CLAIM)

/** Who signed in, as the token says. For calls that work without an active tenant. */
data class SignedInPerson(
    val id: ActorId,
    val email: String?,
    val emailVerified: Boolean,
    val name: String?,
)

/** The tenant, actor and permissions of a validated token, or null when tenant or user is missing or malformed. */
fun Jwt.toRequestContext(): RequestContext? =
    try {
        val tenant = TenantId.parse(getClaimAsString(TENANT_CLAIM).orEmpty())
        require(tenant != TenantId.PLATFORM)
        require(!isOfKey || getClaimAsString(KEY_CLAIM) == "$tenant")
        val id = ActorId.parse((if (isOfKey) getClaimAsString(KEY_ID_CLAIM) else subject).orEmpty())
        RequestContext(
            tenant,
            if (isOfKey) Actor.Key(id) else Actor.User(id),
            getClaimAsStringList(PERMISSIONS_CLAIM).orEmpty().map(::Permission).toSet(),
        )
    } catch (_: IllegalArgumentException) {
        null
    }

private fun Jwt.toPerson(): SignedInPerson? =
    subjectId()?.let {
        SignedInPerson(
            it,
            getClaimAsString("email"),
            getClaimAsBoolean("email_verified") == true,
            getClaimAsString("name"),
        )
    }

private fun Jwt.subjectId(): ActorId? =
    try {
        ActorId.parse(subject.orEmpty())
    } catch (_: IllegalArgumentException) {
        null
    }

/** Refuses the request (403) unless the token grants [permission]. */
fun RequestContext.require(permission: Permission) {
    if (permission !in permissions) throw AccessDeniedException("The token lacks the permission $permission")
}

/**
 * Lets a controller take a [RequestContext], a [SignedInPerson] or an
 * [Actor.Operator]. A token that cannot provide it is refused, and operator
 * tokens never pass for customers' or the other way round.
 */
class RequestContextResolver : HandlerMethodArgumentResolver {
    override fun supportsParameter(parameter: MethodParameter) = parameter.parameterType in SUPPORTED

    override fun resolveArgument(
        parameter: MethodParameter,
        mavContainer: ModelAndViewContainer?,
        webRequest: NativeWebRequest,
        binderFactory: WebDataBinderFactory?,
    ): Any {
        val login = SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken
        val operator = login?.authorities.orEmpty().any { it.authority == OPERATOR_AUTHORITY }
        val token = login?.token?.takeIf { operator == (parameter.parameterType == Actor.Operator::class.java) }
        val value =
            when (parameter.parameterType) {
                RequestContext::class.java -> token?.toRequestContext()
                SignedInPerson::class.java -> token?.takeIf { !it.isOfKey }?.toPerson()
                else -> token?.subjectId()?.let(Actor::Operator)
            }
        return value ?: throw AccessDeniedException("The token names no ${SUPPORTED[parameter.parameterType]}")
    }

    internal companion object {
        const val OPERATOR_AUTHORITY = "OPERATOR"
        val SUPPORTED =
            mapOf(
                RequestContext::class.java to "tenant",
                SignedInPerson::class.java to "person",
                Actor.Operator::class.java to "operator",
            )
    }
}
