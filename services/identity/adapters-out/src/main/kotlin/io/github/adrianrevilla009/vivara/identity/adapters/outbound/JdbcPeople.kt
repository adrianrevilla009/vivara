package io.github.adrianrevilla009.vivara.identity.adapters.outbound

import io.github.adrianrevilla009.vivara.identity.application.Decisions
import io.github.adrianrevilla009.vivara.identity.application.People
import io.github.adrianrevilla009.vivara.identity.application.Work
import io.github.adrianrevilla009.vivara.identity.domain.Decision
import io.github.adrianrevilla009.vivara.identity.domain.DecisionId
import io.github.adrianrevilla009.vivara.identity.domain.Erasure
import io.github.adrianrevilla009.vivara.identity.domain.Purpose
import io.github.adrianrevilla009.vivara.identity.domain.TextVersion
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.util.UUID

@Component
class TransactionalWork(
    private val transaction: TenantTransaction,
    private val jdbc: JdbcClient,
) : Work {
    override fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T = transaction.executeAs(person, work)

    override fun openErasures(): List<Erasure> =
        transaction.executeAcrossTenants(Actor.System) {
            jdbc
                .sql("SELECT * FROM erasure WHERE finished_at IS NULL ORDER BY requested_at")
                .query { row, _ -> row.toErasure() }
                .list()
        }
}

@Repository
class JdbcPeople(
    private val jdbc: JdbcClient,
) : People {
    // The update that changes nothing locks the row; xmax is 0 only for a new one.
    override fun arrive(person: ActorId): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO person (person_id, tenant_id) VALUES (?, ?)
                ON CONFLICT (person_id) DO UPDATE SET person_id = excluded.person_id
                RETURNING xmax = 0
                """.trimIndent(),
            ).params(person.value, TenantId.PLATFORM.value)
            .query(Boolean::class.java)
            .single()
}

@Repository
class JdbcDecisions(
    private val jdbc: JdbcClient,
) : Decisions {
    override fun add(decision: Decision) {
        jdbc
            .sql(
                """
                INSERT INTO decision (id, tenant_id, person_id, purpose, version, granted, decided_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).params(
                decision.id.value,
                TenantId.PLATFORM.value,
                decision.person.value,
                decision.purpose.name,
                decision.version.value,
                decision.granted,
                Timestamp.from(decision.at),
            ).update()
    }

    override fun latest(person: ActorId): List<Decision> =
        jdbc
            .sql("SELECT DISTINCT ON (purpose) * FROM decision WHERE person_id = ? ORDER BY purpose, seq DESC")
            .param(person.value)
            .query { row, _ -> row.toDecision() }
            .list()
            .filterNotNull()

    private fun ResultSet.toDecision() =
        Decision(
            id = DecisionId(getObject("id", UUID::class.java)),
            person = ActorId(getObject("person_id", UUID::class.java)),
            purpose = Purpose.valueOf(getString("purpose")),
            version = TextVersion(getInt("version")),
            granted = getBoolean("granted"),
            at = getTimestamp("decided_at").toInstant(),
        )
}
