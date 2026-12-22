package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.audit.AuditCategory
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
import io.github.adrianrevilla009.vivara.tenant.application.CommandLog
import io.github.adrianrevilla009.vivara.tenant.application.Secrets
import io.github.adrianrevilla009.vivara.tenant.application.Trail
import io.github.adrianrevilla009.vivara.tenant.application.Work
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component
import java.security.SecureRandom
import java.util.Base64

@Component
class TransactionalWork(
    private val transaction: TenantTransaction,
    private val locks: TransactionLocks,
) : Work {
    override fun <T : Any> inTenant(
        tenant: TenantId,
        work: () -> T,
    ): T = transaction.execute(tenant, work)

    override fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T = transaction.executeAs(person, work)

    override fun <T : Any> asPersonAlone(
        person: ActorId,
        work: () -> T,
    ): T =
        transaction.executeAs(person) {
            locks.take("person:$person", "Another change to this account is under way. Try again later.")
            work()
        }

    override fun <T : Any> asOperator(
        operator: Actor.Operator,
        work: () -> T,
    ): T = transaction.executeAcrossTenants(operator, work)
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
    fun trail(outbox: Outbox): Trail =
        OutboxTrail(
            AuditTrail(TimeSource.system()) {
                outbox.append(OutboxEvent(it.id, it.tenantId, it.stream, it.key, it.type, it.payload))
            },
        )

    /** 256 random bits: nobody guesses a link. */
    @Bean
    fun secrets(): Secrets {
        val random = SecureRandom()
        val encoder = Base64.getUrlEncoder().withoutPadding()
        return Secrets { encoder.encodeToString(ByteArray(SECRET_BYTES).also(random::nextBytes)) }
    }

    private companion object {
        const val SECRET_BYTES = 32
    }
}

private class OutboxTrail(
    private val trail: AuditTrail,
) : Trail {
    override fun record(
        tenant: TenantId,
        actor: Actor,
        action: String,
        target: Pair<String, String>,
        details: Map<String, String>,
    ) = trail.record(AuditRecord(tenant, actor, action, target.first, target.second, details))

    override fun looked(
        tenant: TenantId,
        actor: Actor,
        action: String,
        target: Pair<String, String>,
    ) = trail.record(
        AuditRecord(tenant, actor, action, target.first, target.second, category = AuditCategory.ACCESS),
    )
}
