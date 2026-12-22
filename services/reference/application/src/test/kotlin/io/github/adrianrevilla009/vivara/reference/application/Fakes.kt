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
import java.util.UUID

/** In-memory ports. Every call outside a tenant's transaction fails, as the database would. */
class Fakes :
    TenantWork,
    CommandLog,
    Items,
    ItemViews {
    val stored = mutableMapOf<ItemId, Item>()
    val published = mutableListOf<ItemRegistered>()
    val events = ItemEvents { published += it.also { current() } }
    val handled = HandledEvents { tenant, id -> seen.add(tenant to id) }
    private val seen = mutableSetOf<Pair<TenantId, UUID>>()
    private val results = mutableMapOf<Pair<TenantId, IdempotencyKey>, Pair<Fingerprint, String>>()
    private val views = mutableMapOf<ItemId, Pair<TenantId, ItemView>>()
    private var tenant: TenantId? = null

    private fun current(): TenantId = checkNotNull(tenant) { "no tenant transaction" }

    override fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T {
        this.tenant = tenant
        return try {
            work()
        } finally {
            this.tenant = null
        }
    }

    override fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> String,
    ): Outcome<KeyReused, String> {
        val (first, result) = results.getOrPut(current() to key) { fingerprint to command() }
        return if (first == fingerprint) Outcome.success(result) else Outcome.failure(KeyReused)
    }

    override fun add(item: Item) {
        current()
        stored[item.id] = item
    }

    override fun find(id: ItemId): Item? = stored[id]?.takeIf { it.tenantId == current() }

    override fun save(
        tenant: TenantId,
        view: ItemView,
    ) {
        views[view.id] = current() to view
    }

    override fun newest(
        after: ItemId?,
        limit: PageSize,
    ): List<ItemView> =
        views.values
            .filter { it.first == current() }
            .map { it.second }
            .sortedByDescending { it.id.toString() }
            .filter { after == null || it.id.toString() < after.toString() }
            .take(limit.value)
}
