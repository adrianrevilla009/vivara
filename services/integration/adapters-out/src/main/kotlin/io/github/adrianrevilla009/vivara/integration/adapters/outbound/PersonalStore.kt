package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalQueries
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalTables
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.stereotype.Component

/** What was told about a person to the tools of a tenant during the last days. What arrived there is the tenant's. */
@Component
class PersonalStore(
    jdbc: JdbcOperations,
    transaction: TenantTransaction,
    outbox: Outbox,
) : ErasableData by PersonalTables(
        PersonalQueries(
            jdbc,
            transaction::executeAsWholePerson,
            mapOf(
                "deliveries" to
                    "SELECT to_jsonb(d) - 'people' FROM delivery d WHERE :person = ANY (people) ORDER BY id",
            ),
        ),
        { outbox.append(OutboxEvent(it.id, TenantId.PLATFORM, it.stream, it.key, it.type, it.payload)) },
        erase = listOf("DELETE FROM delivery WHERE :person = ANY (people)"),
    )
