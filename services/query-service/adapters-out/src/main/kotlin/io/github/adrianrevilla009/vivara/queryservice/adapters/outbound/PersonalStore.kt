package io.github.adrianrevilla009.vivara.queryservice.adapters.outbound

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
                "days" to "SELECT to_jsonb(d) FROM nutrition_day d WHERE person_id = :person ORDER BY date",
                "targets" to
                    "SELECT to_jsonb(t) FROM nutrition_target t WHERE person_id = :person ORDER BY valid_from",
            )
        val ERASE =
            listOf(
                "DELETE FROM nutrition_day WHERE person_id = :person",
                "DELETE FROM nutrition_target WHERE person_id = :person",
            )
    }
}
