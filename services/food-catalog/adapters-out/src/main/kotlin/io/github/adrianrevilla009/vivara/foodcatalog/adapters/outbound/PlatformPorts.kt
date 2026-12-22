package io.github.adrianrevilla009.vivara.foodcatalog.adapters.outbound

import io.github.adrianrevilla009.vivara.foodcatalog.application.CommandLog
import io.github.adrianrevilla009.vivara.foodcatalog.application.Refusal
import io.github.adrianrevilla009.vivara.foodcatalog.application.Trail
import io.github.adrianrevilla009.vivara.foodcatalog.application.Work
import io.github.adrianrevilla009.vivara.platform.audit.AuditRecord
import io.github.adrianrevilla009.vivara.platform.audit.AuditTrail
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyStore
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component

@Component
class TransactionalWork(
    private val transaction: TenantTransaction,
) : Work {
    override fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T = transaction.execute(tenant, person, work)

    override fun <T : Any> asPlatform(work: () -> T): T = transaction.execute(TenantId.PLATFORM, work)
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
        return Trail { tenant, actor, action, food ->
            trail.record(AuditRecord(tenant, actor, action, "food", "$food"))
        }
    }
}
