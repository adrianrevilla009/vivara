package io.github.adrianrevilla009.vivara.booking.adapters.outbound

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
 * Classes stay, without who gave them.
 */
class PersonalStore(
    jdbc: JdbcOperations,
    transaction: TenantTransaction,
    outbox: Outbox,
    leave: (TenantId, ActorId) -> Unit,
) : ErasableData by PersonalTables(
        PersonalQueries(jdbc, transaction::executeAsWholePerson, EXPORT),
        { outbox.append(OutboxEvent(it.id, TenantId.PLATFORM, it.stream, it.key, it.type, it.payload)) },
        ERASE,
        Farewell(TENANTS, leave),
    ) {
    private companion object {
        val EXPORT =
            mapOf(
                "bookings" to
                    "SELECT to_jsonb(b) || jsonb_build_object('class', s.name, 'place', s.place, " +
                    "'starts_at', s.starts_at) FROM booking b JOIN session s ON s.id = b.session_id " +
                    "WHERE person_id = :person ORDER BY s.starts_at",
                "classesGiven" to
                    "SELECT to_jsonb(s) FROM session s WHERE instructor_id = :person ORDER BY starts_at",
            )
        val ERASE =
            listOf(
                "DELETE FROM booking WHERE person_id = :person",
                "DELETE FROM member WHERE person_id = :person",
                "UPDATE weekly_class SET instructor_id = NULL, instructor_name = NULL " +
                    "WHERE instructor_id = :person",
                "UPDATE session SET instructor_id = NULL, instructor_name = NULL WHERE instructor_id = :person",
            )
        const val TENANTS =
            "SELECT tenant_id FROM booking " +
                "WHERE person_id = :person UNION SELECT tenant_id FROM member WHERE person_id = :person"
    }
}
