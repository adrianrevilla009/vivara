package io.github.adrianrevilla009.vivara.platform.kernel.context

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId

/** Who performs an action. */
sealed interface Actor {
    /** A signed-in person. */
    data class User(
        val id: ActorId,
    ) : Actor

    /** Another service, authenticated with client credentials. */
    data class Service(
        val name: String,
    ) : Actor {
        init {
            require(name.matches(SERVICE_NAME)) { "Invalid service name: '$name'" }
        }
    }

    /** The platform itself: schedulers, migrations, event relays. */
    data object System : Actor
}

/** The tenant and actor an operation runs for; passed to every use case. */
data class RequestContext(
    val tenantId: TenantId,
    val actor: Actor,
)

private val SERVICE_NAME = Regex("^[a-z][a-z0-9-]{1,62}$")
