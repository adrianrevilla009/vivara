package io.github.adrianrevilla009.vivara.training.adapters.outbound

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
                "workouts" to "SELECT to_jsonb(w) FROM workout w WHERE person_id = :person ORDER BY done_on, id",
                "sets" to "SELECT to_jsonb(s) FROM work_set s " +
                    "WHERE person_id = :person ORDER BY workout_id, place",
                "programs" to "SELECT to_jsonb(a) FROM assignment a WHERE person_id = :person ORDER BY starts_on",
                "results" to "SELECT to_jsonb(r) FROM result r WHERE person_id = :person ORDER BY done_on",
                "figures" to "SELECT to_jsonb(f) FROM figure f WHERE person_id = :person ORDER BY noted_on, kind",
                "leaderboardName" to "SELECT to_jsonb(v) FROM visibility v WHERE person_id = :person",
                "consents" to "SELECT to_jsonb(c) FROM health_consent c WHERE person_id = :person",
            )
        val ERASE =
            listOf(
                "DELETE FROM work_set WHERE person_id = :person",
                "DELETE FROM workout WHERE person_id = :person",
                "DELETE FROM assignment WHERE person_id = :person",
                "DELETE FROM result WHERE person_id = :person",
                "DELETE FROM visibility WHERE person_id = :person",
                "DELETE FROM figure WHERE person_id = :person",
                "DELETE FROM member WHERE person_id = :person",
                "DELETE FROM health_consent WHERE person_id = :person",
            )
    }
}
