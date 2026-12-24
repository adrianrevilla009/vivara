package io.github.adrianrevilla009.vivara.platform.kernel.context

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId

/** Who performs an action. */
sealed interface Actor {
    /** A signed-in person. */
    data class User(
        val id: ActorId,
    ) : Actor

    /** Someone who runs the platform; signs in separately and belongs to no tenant. */
    data class Operator(
        val id: ActorId,
    ) : Actor

    /** A program that a tenant lets act for it, with a key that the tenant made. No person sits behind it. */
    data class Key(
        val id: ActorId,
    ) : Actor

    /** Another service, authenticated with client credentials. */
    data class Service(
        val name: ServiceName,
    ) : Actor

    /** The platform itself: schedulers, migrations, event relays. */
    data object System : Actor
}

/** Something a role may allow, as `<what>:<action>`, e.g. `invoices:read`. */
@JvmInline
value class Permission(
    val value: String,
) {
    init {
        require(PERMISSION.matches(value)) { "Invalid permission: '$value'" }
    }

    override fun toString(): String = value
}

private val PERMISSION = Regex("^[a-z][a-z-]{0,40}:[a-z][a-z-]{0,20}$")

/** The tenant and actor an operation runs for; passed to every use case. */
data class RequestContext(
    val tenantId: TenantId,
    val actor: Actor,
    val permissions: Set<Permission> = emptySet(),
)

/** A service's name as a lower-case slug, e.g. `billing`. */
@JvmInline
value class ServiceName(
    val value: String,
) {
    init {
        require(value.matches(SERVICE_NAME)) { "Invalid service name: '$value'" }
    }

    override fun toString(): String = value
}

private val SERVICE_NAME = Regex("^[a-z][a-z0-9-]{1,62}$")
