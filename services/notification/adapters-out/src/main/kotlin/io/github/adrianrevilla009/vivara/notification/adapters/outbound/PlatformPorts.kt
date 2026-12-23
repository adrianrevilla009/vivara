package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.notification.application.Tally
import io.github.adrianrevilla009.vivara.notification.application.Trail
import io.github.adrianrevilla009.vivara.notification.application.Work
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.platform.audit.AuditCategory
import io.github.adrianrevilla009.vivara.platform.audit.AuditRecord
import io.github.adrianrevilla009.vivara.platform.audit.AuditTrail
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.opentelemetry.api.GlobalOpenTelemetry
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component

@Component
class TransactionalWork(
    private val transaction: TenantTransaction,
) : Work {
    override fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T = transaction.execute(tenant, work)
}

/** Ports the platform libraries implement as they are. */
@Configuration(proxyBeanMethods = false)
class PlatformPorts {
    @Bean
    fun trail(outbox: Outbox): Trail {
        val trail =
            AuditTrail(TimeSource.system()) {
                outbox.append(OutboxEvent(it.id, it.tenantId, it.stream, it.key, it.type, it.payload))
            }
        return object : Trail {
            override fun retried(
                tenant: TenantId,
                operator: Actor.Operator,
                message: MessageId,
            ) = trail.record(AuditRecord(tenant, operator, "message.retried", "message", "$message"))

            override fun listed(operator: Actor.Operator) =
                trail.record(
                    AuditRecord(
                        TenantId.PLATFORM,
                        operator,
                        "message.failed-listed",
                        "platform",
                        "messages",
                        category = AuditCategory.ACCESS,
                    ),
                )
        }
    }

    /** The OpenTelemetry agent takes the counter to Prometheus, as `vivara_notification_messages_total`. */
    @Bean
    fun tally(): Tally {
        val counter = GlobalOpenTelemetry.getMeter("vivara.notification").counterBuilder("vivara.notification.messages")
        val messages = counter.setDescription("Messages by what became of them").build()
        val (channelKey, outcomeKey) = listOf("channel", "outcome").map { AttributeKey.stringKey(it) }

        fun labels(
            channel: Channel,
            outcome: String,
        ) = Attributes.of(channelKey, channel.name.lowercase(), outcomeKey, outcome)
        // They start at zero, or an alert on the increase would miss the very first one.
        Channel.entries.forEach { channel ->
            listOf("failed", "retried").forEach { messages.add(0, labels(channel, it)) }
        }
        return Tally { channel, outcome -> messages.add(1, labels(channel, outcome)) }
    }
}
