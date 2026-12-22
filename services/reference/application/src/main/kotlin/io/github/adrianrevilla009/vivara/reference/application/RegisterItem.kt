package io.github.adrianrevilla009.vivara.reference.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.idempotency.KeyReused
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.reference.domain.Item
import io.github.adrianrevilla009.vivara.reference.domain.ItemId
import io.github.adrianrevilla009.vivara.reference.domain.ItemName
import java.time.temporal.ChronoUnit

data class RegisterItem(
    val key: IdempotencyKey,
    val name: ItemName,
)

/** Stores a new item and its event in one transaction, once per idempotency key. */
class RegisterItemHandler(
    private val work: TenantWork,
    private val log: CommandLog,
    private val items: Items,
    private val events: ItemEvents,
    private val ids: UuidV7,
    private val time: TimeSource,
) {
    fun handle(
        context: RequestContext,
        command: RegisterItem,
    ): Outcome<KeyReused, ItemId> =
        work.run(context.tenantId) {
            log
                .once(context.tenantId, command.key, fingerprint(context, command)) {
                    // Milliseconds survive every store and wire format unchanged.
                    val now = time.now().truncatedTo(ChronoUnit.MILLIS)
                    val item = Item(ItemId(ids.next()), context.tenantId, command.name, now)
                    items.add(item)
                    events.publish(item.registered())
                    item.id.toString()
                }.map(ItemId::parse)
        }

    private fun fingerprint(
        context: RequestContext,
        command: RegisterItem,
    ) = Fingerprint.of(context.actor, "register-item", command.name.value)
}
