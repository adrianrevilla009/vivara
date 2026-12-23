package io.github.adrianrevilla009.vivara.booking.adapters.outbound

import io.github.adrianrevilla009.vivara.booking.application.Codes
import io.github.adrianrevilla009.vivara.booking.application.CommandLog
import io.github.adrianrevilla009.vivara.booking.application.Refusal
import io.github.adrianrevilla009.vivara.booking.application.Trail
import io.github.adrianrevilla009.vivara.booking.application.Work
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.CheckInCode
import io.github.adrianrevilla009.vivara.platform.audit.AuditRecord
import io.github.adrianrevilla009.vivara.platform.audit.AuditTrail
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyStore
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.security.SecureRandom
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

    override fun tenantsWithWeeklyClasses(): List<TenantId> =
        transaction.executeAcrossTenants(Actor.System) {
            jdbc
                .sql("SELECT DISTINCT tenant_id FROM weekly_class")
                .query { row, _ -> TenantId(row.uuid("tenant_id")) }
                .list()
        }

    override fun unpaidSince(before: Instant): List<Pair<TenantId, BookingId>> =
        transaction.executeAcrossTenants(Actor.System) {
            jdbc
                .sql("SELECT tenant_id, id FROM booking WHERE paying_since < :before AND status = 'PAYING'")
                .param("before", before.sql())
                .query { row, _ -> TenantId(row.uuid("tenant_id")) to BookingId(row.uuid("id")) }
                .list()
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
    fun codes(): Codes {
        val random = SecureRandom()
        return Codes {
            val letters = List(CheckInCode.LENGTH) { CheckInCode.ALPHABET[random.nextInt(CheckInCode.ALPHABET.length)] }
            CheckInCode(letters.joinToString(""))
        }
    }
}
