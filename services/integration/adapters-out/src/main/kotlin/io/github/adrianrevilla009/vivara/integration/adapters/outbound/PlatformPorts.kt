package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import io.github.adrianrevilla009.vivara.integration.application.CommandLog
import io.github.adrianrevilla009.vivara.integration.application.HandledEvents
import io.github.adrianrevilla009.vivara.integration.application.Refusal
import io.github.adrianrevilla009.vivara.integration.application.Tally
import io.github.adrianrevilla009.vivara.integration.application.Trail
import io.github.adrianrevilla009.vivara.integration.application.Work
import io.github.adrianrevilla009.vivara.platform.audit.AuditRecord
import io.github.adrianrevilla009.vivara.platform.audit.AuditTrail
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyStore
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.outbox.Inbox
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.opentelemetry.api.GlobalOpenTelemetry
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

@Component
class TransactionalWork(
    private val transaction: TenantTransaction,
    private val jdbc: JdbcClient,
) : Work {
    override fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T = transaction.execute(tenant, work)

    override fun <T : Any> runAlone(
        tenant: TenantId,
        work: () -> T,
    ): T =
        transaction.execute(tenant) {
            jdbc
                .sql("SELECT pg_advisory_xact_lock(hashtextextended(:tenant, 0))")
                .param("tenant", "$tenant")
                .query { _, _ -> 1 }
                .list()
            work()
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
    fun handledEvents(inbox: Inbox) = HandledEvents { tenant, event -> inbox.firstTime("webhooks", tenant, event) }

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

    /** The OpenTelemetry agent takes the counter to Prometheus, as `vivara_integration_deliveries_total`. */
    @Bean
    fun tally(): Tally {
        val counter = GlobalOpenTelemetry.getMeter("vivara.integration").counterBuilder("vivara.integration.deliveries")
        val deliveries = counter.setDescription("Attempts to call a webhook by how they ended").build()
        val outcome = AttributeKey.stringKey("outcome")
        return Tally { deliveries.add(1, Attributes.of(outcome, it)) }
    }
}
