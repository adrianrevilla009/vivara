package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.platform.privacy.Farewell
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalQueries
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalTables
import org.springframework.jdbc.core.JdbcOperations

/**
 * What this service holds about a person, and what goes with them.
 * Nothing is deleted: the law wants invoices and what belongs to them for six years. They hold an id and no name,
 * and with the account gone nothing says whose id it was. Memberships end, so that nobody pays on.
 */
class PersonalStore(
    jdbc: JdbcOperations,
    transaction: TenantTransaction,
    outbox: Outbox,
    leave: (TenantId, ActorId) -> Unit,
) : ErasableData by PersonalTables(
        PersonalQueries(jdbc, transaction::executeAsWholePerson, EXPORT),
        { outbox.append(OutboxEvent(it.id, TenantId.PLATFORM, it.stream, it.key, it.type, it.payload)) },
        erase = emptyList(),
        Farewell(TENANTS, leave),
    ) {
    private companion object {
        val EXPORT =
            mapOf(
                "purchases" to "SELECT to_jsonb(p) - 'checkout' " +
                    "FROM purchase p WHERE person_id = :person ORDER BY at",
                "memberships" to "SELECT to_jsonb(m) FROM membership m WHERE person_id = :person",
                "invoices" to "SELECT to_jsonb(i) FROM invoice i WHERE person_id = :person ORDER BY issued_at",
                "credits" to "SELECT to_jsonb(e) FROM credit_entry e WHERE person_id = :person ORDER BY id",
                "creditsLeft" to "SELECT to_jsonb(l) FROM credit_lot l WHERE person_id = :person",
                "paidBookings" to "SELECT to_jsonb(p) FROM booking_payment p WHERE person_id = :person",
            )
        const val TENANTS =
            "SELECT DISTINCT tenant_id FROM membership WHERE person_id = :person AND status <> 'ENDED'"
    }
}
