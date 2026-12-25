package io.github.adrianrevilla009.vivara.nutrition.adapters.outbound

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
 * Recipes that the tenant shares stay, without their author.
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
                "diary" to "SELECT to_jsonb(e) FROM diary_entry e " +
                    "WHERE person_id = :person ORDER BY date, position",
                "targets" to "SELECT to_jsonb(t) FROM target t WHERE person_id = :person ORDER BY valid_from",
                "recipes" to "SELECT to_jsonb(r) FROM recipe r WHERE author_id = :person",
                "consents" to "SELECT to_jsonb(c) FROM health_consent c WHERE person_id = :person",
            )
        val ERASE =
            listOf(
                "DELETE FROM diary_entry WHERE person_id = :person",
                "DELETE FROM diary_day WHERE person_id = :person",
                "DELETE FROM target WHERE person_id = :person",
                "DELETE FROM recipe WHERE author_id = :person AND NOT shared",
                "UPDATE recipe SET author_id = '00000000-0000-0000-0000-000000000000' WHERE author_id = :person",
                "DELETE FROM health_consent WHERE person_id = :person",
            )
    }
}
