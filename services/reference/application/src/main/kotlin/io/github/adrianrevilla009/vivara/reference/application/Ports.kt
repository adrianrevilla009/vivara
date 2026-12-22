package io.github.adrianrevilla009.vivara.reference.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.idempotency.KeyReused
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.reference.domain.Item
import io.github.adrianrevilla009.vivara.reference.domain.ItemId
import io.github.adrianrevilla009.vivara.reference.domain.ItemRegistered
import java.time.Instant
import java.util.UUID

/** Runs work in one transaction that sees one tenant's data. */
interface TenantWork {
    fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T
}

/** Runs a command once per key; call it inside [TenantWork]. */
fun interface CommandLog {
    fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> String,
    ): Outcome<KeyReused, String>
}

interface Items {
    fun add(item: Item)

    fun find(id: ItemId): Item?
}

fun interface ItemEvents {
    fun publish(event: ItemRegistered)
}

/** Event ids the projection already handled. */
fun interface HandledEvents {
    fun firstTime(
        tenant: TenantId,
        eventId: UUID,
    ): Boolean
}

/** What the list screen shows. Built from events, so it can lag behind [Items]. */
data class ItemView(
    val id: ItemId,
    val name: String,
    val registeredAt: Instant,
)

interface ItemViews {
    fun save(
        tenant: TenantId,
        view: ItemView,
    )

    /** Newest first, starting below [after]. */
    fun newest(
        after: ItemId?,
        limit: PageSize,
    ): List<ItemView>
}
