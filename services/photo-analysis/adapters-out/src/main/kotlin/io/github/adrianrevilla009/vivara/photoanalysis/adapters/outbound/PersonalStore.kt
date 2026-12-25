package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalQueries
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalTables
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.stereotype.Component

/**
 * What this service holds about a person, and what goes with them.
 * A photo is kept only until it is read, so the export has none.
 */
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
                "analyses" to
                    "SELECT to_jsonb(a) - 'fingerprint' " +
                    "FROM analysis a WHERE person_id = :person ORDER BY asked_at",
                "usage" to "SELECT to_jsonb(u) FROM usage_day u WHERE person_id = :person ORDER BY day",
                "consents" to "SELECT to_jsonb(c) FROM health_consent c WHERE person_id = :person",
            )
        val ERASE =
            listOf(
                "DELETE FROM photo WHERE person_id = :person",
                "DELETE FROM job WHERE person_id = :person",
                "DELETE FROM analysis WHERE person_id = :person",
                "DELETE FROM usage_day WHERE person_id = :person",
                "DELETE FROM health_consent WHERE person_id = :person",
            )
    }
}
