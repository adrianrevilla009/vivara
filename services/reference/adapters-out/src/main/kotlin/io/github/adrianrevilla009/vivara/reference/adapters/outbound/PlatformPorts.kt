package io.github.adrianrevilla009.vivara.reference.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyStore
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.outbox.Inbox
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.reference.application.CommandLog
import io.github.adrianrevilla009.vivara.reference.application.HandledEvents
import io.github.adrianrevilla009.vivara.reference.application.TenantWork
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component

@Component
class TransactionalTenantWork(
    private val transaction: TenantTransaction,
) : TenantWork {
    override fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T = transaction.execute(tenant, work)
}

/** Ports the platform libraries implement as they are. */
@Configuration(proxyBeanMethods = false)
class PlatformPorts {
    @Bean
    fun commandLog(store: IdempotencyStore) = CommandLog(store::once)

    @Bean
    fun handledEvents(inbox: Inbox) = HandledEvents { tenant, eventId -> inbox.firstTime("item-view", tenant, eventId) }
}
