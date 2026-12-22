package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import io.github.adrianrevilla009.vivara.dataloader.application.Background
import io.github.adrianrevilla009.vivara.dataloader.application.CommandLog
import io.github.adrianrevilla009.vivara.dataloader.application.Refusal
import io.github.adrianrevilla009.vivara.dataloader.application.Trail
import io.github.adrianrevilla009.vivara.dataloader.application.Work
import io.github.adrianrevilla009.vivara.platform.audit.AuditRecord
import io.github.adrianrevilla009.vivara.platform.audit.AuditTrail
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyStore
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component

@Component
class PlatformWork(
    private val transaction: TenantTransaction,
) : Work {
    override fun <T : Any> run(work: () -> T): T = transaction.execute(TenantId.PLATFORM, work)
}

/** Ports the platform libraries implement as they are. */
@Configuration(proxyBeanMethods = false)
class PlatformPorts {
    @Bean
    fun commandLog(store: IdempotencyStore) =
        CommandLog { key, actor, source, command ->
            val fingerprint = Fingerprint.of(actor, "load", source.name)
            store.onceUnlessRefused(TenantId.PLATFORM, key, fingerprint, Refusal.KEY_REUSED, command)
        }

    @Bean
    fun trail(outbox: Outbox): Trail {
        val trail =
            AuditTrail(TimeSource.system()) {
                outbox.append(OutboxEvent(it.id, it.tenantId, it.stream, it.key, it.type, it.payload))
            }
        return Trail { actor, run ->
            val details = mapOf("source" to run.source.name)
            trail.record(AuditRecord(TenantId.PLATFORM, actor, "load.started", "load", "${run.id}", details))
        }
    }

    @Bean
    fun background(): Background {
        val log = LoggerFactory.getLogger(Background::class.java)
        return Background { work ->
            Thread
                .ofVirtual()
                .name("load")
                .uncaughtExceptionHandler { _, failure -> log.error("Background work failed", failure) }
                .start(work)
        }
    }
}
