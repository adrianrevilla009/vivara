package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.platform.privacy.Farewell
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalQueries
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalTables
import io.github.adrianrevilla009.vivara.platform.privacy.PrivacyMessage
import io.github.adrianrevilla009.vivara.tenant.application.EraseMembers
import org.springframework.jdbc.core.JdbcOperations

/** Memberships, and the account that people sign in with. */
class PersonalStore private constructor(
    private val tables: PersonalTables,
    private val members: EraseMembers,
) : ErasableData by tables {
    constructor(jdbc: JdbcOperations, transaction: TenantTransaction, outbox: Outbox, members: EraseMembers) : this(
        PersonalTables(
            PersonalQueries(jdbc, transaction::executeAsWholePerson, EXPORT),
            { outbox.append(OutboxEvent(it.id, TenantId.PLATFORM, it.stream, it.key, it.type, it.payload)) },
            ERASE,
            Farewell(TENANTS, members::leave),
        ),
        members,
    )

    override fun erase(
        person: ActorId,
        answer: PrivacyMessage,
    ) {
        members.closeAccount(person)
        tables.erase(person, answer)
    }

    private companion object {
        val EXPORT =
            mapOf(
                "memberships" to
                    "SELECT to_jsonb(m) || jsonb_build_object('tenant', t.name) FROM member m JOIN tenant t " +
                    "USING (tenant_id) WHERE person_id = :person ORDER BY joined_at",
            )

        // Open invitations have gone with the membership; accepted ones belong to those who accepted.
        val ERASE = listOf("UPDATE invitation SET invited_by = NULL WHERE invited_by = :person")
        const val TENANTS = "SELECT tenant_id FROM member WHERE person_id = :person"
    }
}
