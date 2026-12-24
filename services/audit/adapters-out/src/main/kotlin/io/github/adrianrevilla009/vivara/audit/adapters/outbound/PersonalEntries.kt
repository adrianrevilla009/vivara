package io.github.adrianrevilla009.vivara.audit.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalData
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalQueries
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.stereotype.Component

/** What a person did and what was done to them, without saying which other person did it. */
@Component
class PersonalEntries(
    jdbc: JdbcOperations,
    transaction: TenantTransaction,
) : PersonalData by PersonalQueries(
        jdbc,
        transaction::executeAsWholePerson,
        mapOf(
            "actions" to "SELECT to_jsonb(e) FROM audit_entry e WHERE actor_id = :person::text ORDER BY occurred_at",
            "done" to
                "SELECT to_jsonb(e) - 'actor_id' FROM audit_entry e WHERE actor_id <> :person::text " +
                "AND :person::text IN (target_id, details->>'personId', details->>'person') ORDER BY occurred_at",
        ),
    )
