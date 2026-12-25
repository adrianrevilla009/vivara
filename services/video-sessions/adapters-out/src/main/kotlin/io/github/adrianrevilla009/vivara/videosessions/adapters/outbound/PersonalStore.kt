package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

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
 * A client keeps the summaries of a professional who goes. Private notes are not in the export of the client:
 * they are the working notes of the professional, and go with the appointment.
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
                "appointments" to
                    "SELECT to_jsonb(a) FROM appointment a " +
                    "WHERE :person IN (client, professional) ORDER BY starts_at",
                "answers" to "SELECT to_jsonb(a) FROM answers a WHERE client = :person",
                "summaries" to "SELECT to_jsonb(s) FROM summary s WHERE client = :person AND shared",
                "notesWritten" to "SELECT to_jsonb(n) FROM private_note n WHERE professional = :person",
                "offer" to "SELECT to_jsonb(o) FROM offer o WHERE professional = :person",
                "consents" to "SELECT to_jsonb(c) FROM health_consent c WHERE person_id = :person",
            )
        val ERASE =
            listOf(
                "DELETE FROM appointment WHERE client = :person",
                "DELETE FROM private_note WHERE professional = :person",
                "DELETE FROM attendance WHERE person_id = :person",
                "DELETE FROM offer WHERE professional = :person",
                "UPDATE answers SET professional = '00000000-0000-0000-0000-000000000000' " +
                    "WHERE professional = :person",
                "DELETE FROM summary WHERE professional = :person AND NOT shared",
                "UPDATE summary SET professional = '00000000-0000-0000-0000-000000000000' " +
                    "WHERE professional = :person",
                "UPDATE appointment SET professional = '00000000-0000-0000-0000-000000000000', " +
                    "professional_name = '-' WHERE professional = :person",
                "DELETE FROM member WHERE person_id = :person",
                "DELETE FROM health_consent WHERE person_id = :person",
            )
        const val TENANTS =
            "SELECT tenant_id FROM appointment WHERE :person IN (client, professional) " +
                "UNION SELECT tenant_id FROM offer WHERE professional = :person " +
                "UNION SELECT tenant_id FROM member WHERE person_id = :person"
    }
}
