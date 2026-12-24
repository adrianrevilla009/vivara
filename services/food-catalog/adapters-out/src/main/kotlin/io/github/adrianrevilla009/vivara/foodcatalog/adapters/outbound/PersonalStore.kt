package io.github.adrianrevilla009.vivara.foodcatalog.adapters.outbound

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
 * Foods that the tenant shares stay, without their author.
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
                "foods" to
                    "SELECT to_jsonb(f) - '{words,name_key,names_key}'::text[] " +
                    "FROM own_food f WHERE author_id = :person",
            )
        val ERASE =
            listOf(
                "DELETE FROM own_food WHERE author_id = :person AND NOT shared",
                "UPDATE own_food SET author_id = '00000000-0000-0000-0000-000000000000' WHERE author_id = :person",
            )
    }
}
