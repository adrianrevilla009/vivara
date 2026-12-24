package io.github.adrianrevilla009.vivara.chat.application

import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.util.concurrent.ConcurrentHashMap

/** Hears which conversation to look at again; null means that anything may have changed. */
fun interface Listener {
    fun changed(conversation: ConversationId?)
}

/**
 * Passes changes on to whoever listens at this instance. It says where something happened and never what, so nothing
 * is lost with it: whoever connects asks for everything they do not have.
 */
class Listen {
    private data class Place(
        val tenant: TenantId,
        val person: ActorId,
    )

    private val listeners = ConcurrentHashMap<Place, Set<Listener>>()

    /** Close the answer to stop listening. Null when the person listens often enough already. */
    fun join(
        tenant: TenantId,
        person: ActorId,
        listener: Listener,
    ): AutoCloseable? {
        val place = Place(tenant, person)
        val now =
            listeners.compute(place) { _, known ->
                known.orEmpty().let {
                    if (it.size <
                        MOST
                    ) {
                        it + listener
                    } else {
                        it
                    }
                }
            }
        if (listener !in now.orEmpty()) return null
        return AutoCloseable { listeners.computeIfPresent(place) { _, known -> (known - listener).ifEmpty { null } } }
    }

    fun changed(
        tenant: TenantId,
        members: Collection<ActorId>,
        conversation: ConversationId,
    ) = members.forEach { person -> listeners[Place(tenant, person)]?.forEach { it.changed(conversation) } }

    /** Changes may have been missed. */
    fun lookAgain() = listeners.values.forEach { all -> all.forEach { it.changed(null) } }

    private companion object {
        /** Tabs and devices of one person. */
        const val MOST = 10
    }
}
