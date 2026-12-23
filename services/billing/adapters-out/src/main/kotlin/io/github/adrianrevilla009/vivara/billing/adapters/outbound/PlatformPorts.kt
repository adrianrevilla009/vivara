package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import io.github.adrianrevilla009.vivara.billing.application.CommandLog
import io.github.adrianrevilla009.vivara.billing.application.News
import io.github.adrianrevilla009.vivara.billing.application.ProviderFailure
import io.github.adrianrevilla009.vivara.billing.application.Refusal
import io.github.adrianrevilla009.vivara.billing.application.Trail
import io.github.adrianrevilla009.vivara.billing.application.Work
import io.github.adrianrevilla009.vivara.platform.audit.AuditRecord
import io.github.adrianrevilla009.vivara.platform.audit.AuditTrail
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyStore
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.sql.SQLException
import java.time.Instant

@Component
class TransactionalWork(
    private val transaction: TenantTransaction,
    private val jdbc: JdbcClient,
) : Work {
    override fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T = transaction.execute(tenant, work)

    override fun <T : Any> withProvider(
        tenant: TenantId,
        work: () -> T,
    ): T =
        transaction.execute(tenant) {
            takeTurn(tenant)
            work()
        }

    /** Whoever waits holds a connection, so the wait is short. */
    private fun takeTurn(tenant: TenantId) {
        jdbc.sql("SET LOCAL lock_timeout = '5s'").update()
        try {
            jdbc
                .sql("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:name, 0))")
                .param("name", "provider:$tenant")
                .query(Int::class.java)
                .single()
        } catch (failure: DataAccessException) {
            val state = (failure.rootCause as? SQLException)?.sqlState
            if (state != LOCK_NOT_AVAILABLE) throw failure
            throw ProviderFailure("Others in this tenant wait for the provider", failure)
        }
        jdbc.sql("SET LOCAL lock_timeout TO DEFAULT").update()
    }

    override fun withExpiredCredits(now: Instant): List<Pair<TenantId, ActorId>> =
        transaction.executeAcrossTenants(Actor.System) {
            jdbc
                .sql(
                    """
                    SELECT DISTINCT l.tenant_id, l.person_id
                    FROM credit_lot l JOIN credit_entry e ON e.lot_id = l.id
                    WHERE l.expires_at <= :now
                    GROUP BY l.id HAVING sum(e.credits) > 0
                    """,
                ).param("now", now.sql())
                .query { row, _ -> TenantId(row.uuid("tenant_id")) to ActorId(row.uuid("person_id")) }
                .list()
        }

    private companion object {
        const val LOCK_NOT_AVAILABLE = "55P03"
    }
}

/** Ports the platform libraries implement as they are. */
@Configuration(proxyBeanMethods = false)
class PlatformPorts {
    @Bean
    fun commandLog(store: IdempotencyStore) =
        CommandLog { tenant, key, fingerprint, command ->
            store.onceUnlessRefused(tenant, key, fingerprint, Refusal.KEY_REUSED, command)
        }

    @Bean
    fun trail(outbox: Outbox): Trail {
        val trail =
            AuditTrail(TimeSource.system()) {
                outbox.append(OutboxEvent(it.id, it.tenantId, it.stream, it.key, it.type, it.payload))
            }
        return Trail { tenant, actor, action, (type, id), details ->
            trail.record(AuditRecord(tenant, actor, action, type, id, details))
        }
    }

    @Bean
    fun news(jdbc: JdbcClient) =
        News { id ->
            jdbc
                .sql("INSERT INTO provider_message (id, tenant_id) VALUES (:id, $TENANT) ON CONFLICT DO NOTHING")
                .param("id", id)
                .update() == 1
        }
}
