package io.github.adrianrevilla009.vivara.audit.adapters.outbound

import io.github.adrianrevilla009.vivara.audit.application.Entries
import io.github.adrianrevilla009.vivara.audit.application.TenantWork
import io.github.adrianrevilla009.vivara.audit.domain.ActorType
import io.github.adrianrevilla009.vivara.audit.domain.AuditEntry
import io.github.adrianrevilla009.vivara.audit.domain.Category
import io.github.adrianrevilla009.vivara.audit.domain.EntryId
import io.github.adrianrevilla009.vivara.audit.domain.RecordedActor
import io.github.adrianrevilla009.vivara.audit.domain.Target
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import tools.jackson.databind.json.JsonMapper
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

@Component
class TransactionalTenantWork(
    private val transaction: TenantTransaction,
) : TenantWork {
    override fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T = transaction.execute(tenant, work)
}

/** Row-level security limits every statement to the tenant of the transaction. */
@Repository
class JdbcEntries(
    private val jdbc: JdbcClient,
) : Entries {
    private val json = JsonMapper()

    override fun append(entry: AuditEntry) {
        jdbc
            .sql(
                """
                INSERT INTO audit_entry
                  (tenant_id, id, category, actor_type, actor_id, action, target_type, target_id, details, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                ON CONFLICT DO NOTHING
                """.trimIndent(),
            ).params(
                entry.tenantId.value,
                entry.id.value,
                entry.category.name,
                entry.actor.type.name,
                entry.actor.id,
                entry.action,
                entry.target.type,
                entry.target.id,
                json.writeValueAsString(entry.details),
                entry.occurredAt.atOffset(ZoneOffset.UTC),
            ).update()
    }

    // Ids are UUIDv7, so their order is the order in which things happened.
    override fun newest(
        after: EntryId?,
        limit: PageSize,
    ): List<AuditEntry> =
        jdbc
            .sql(
                """
                SELECT * FROM audit_entry
                WHERE cast(:after AS uuid) IS NULL OR id < :after
                ORDER BY id DESC LIMIT :limit
                """.trimIndent(),
            ).param("after", after?.value)
            .param("limit", limit.value)
            .query { row, _ -> row.toEntry() }
            .list()

    private fun ResultSet.toEntry() =
        AuditEntry(
            id = EntryId(getObject("id", UUID::class.java)),
            tenantId = TenantId(getObject("tenant_id", UUID::class.java)),
            category = Category.valueOf(getString("category")),
            actor = RecordedActor(ActorType.valueOf(getString("actor_type")), getString("actor_id")),
            action = getString("action"),
            target = Target(getString("target_type"), getString("target_id")),
            details =
                json.readTree(getString("details")).properties().associate { (key, value) ->
                    key to
                        value.asString()
                },
            occurredAt = getObject("occurred_at", OffsetDateTime::class.java).toInstant(),
        )
}
