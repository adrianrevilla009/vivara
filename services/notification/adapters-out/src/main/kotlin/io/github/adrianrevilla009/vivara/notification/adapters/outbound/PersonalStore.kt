package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalQueries
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalTables
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.stereotype.Component

/** What this service holds about a person, and what goes with them. */
@Component
class PersonalStore(
    jdbc: JdbcOperations,
    transaction: TenantTransaction,
    outbox: Outbox,
) : ErasableData by PersonalTables(
        PersonalQueries(jdbc, transaction::executeAsWholePerson, EXPORT),
        { outbox.append(OutboxEvent(it.id, TenantId.PLATFORM, it.stream, it.key, it.type, it.payload)) },
        ERASE,
    ) {
    private companion object {
        val EXPORT =
            mapOf(
                "settings" to "SELECT to_jsonb(c) FROM contact c WHERE person_id = :person",
                "devices" to
                    "SELECT to_jsonb(s) - '{key,secret}'::text[] FROM subscription s WHERE person_id = :person",
                "messages" to "SELECT to_jsonb(m) FROM message m WHERE person_id = :person ORDER BY starts_at",
            )
        val ERASE =
            listOf(
                "DELETE FROM message WHERE person_id = :person",
                "DELETE FROM subscription WHERE person_id = :person",
                "DELETE FROM contact WHERE person_id = :person",
                "DELETE FROM member WHERE person_id = :person",
            )
    }
}
