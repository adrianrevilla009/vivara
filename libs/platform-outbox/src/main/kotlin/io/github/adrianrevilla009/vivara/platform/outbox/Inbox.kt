package io.github.adrianrevilla009.vivara.platform.outbox

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.JdbcOperations
import java.util.UUID

/** Remembers which events a consumer handled, in the transaction that handles them. */
class Inbox(
    private val jdbc: JdbcOperations,
) {
    /** True the first time [consumer] sees [eventId]; false for a redelivery. */
    fun firstTime(
        consumer: String,
        tenant: TenantId,
        eventId: UUID,
    ): Boolean {
        jdbc.update(PURGE, tenant.value)
        return jdbc.update(INSERT, consumer, eventId, tenant.value) == 1
    }

    private companion object {
        // Longer than Kafka keeps a message, so a redelivery is always recognized.
        const val PURGE = "DELETE FROM inbox WHERE tenant_id = ? AND received_at < now() - interval '30 days'"
        const val INSERT = "INSERT INTO inbox (consumer, event_id, tenant_id) VALUES (?, ?, ?) ON CONFLICT DO NOTHING"
    }
}
