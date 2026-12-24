package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.audit.AuditCategory
import io.github.adrianrevilla009.vivara.platform.audit.AuditRecord
import io.github.adrianrevilla009.vivara.platform.audit.AuditTrail
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyStore
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.videosessions.application.AccessLog
import io.github.adrianrevilla009.vivara.videosessions.application.AppointmentEvents
import io.github.adrianrevilla009.vivara.videosessions.application.CommandLog
import io.github.adrianrevilla009.vivara.videosessions.application.Refusal
import io.github.adrianrevilla009.vivara.videosessions.application.Work
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.Change
import org.apache.avro.generic.GenericRecordBuilder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class TransactionalWork(
    private val transaction: TenantTransaction,
) : Work {
    override fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T = transaction.execute(tenant, person, work)

    override fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T = transaction.execute(tenant, work)

    override fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T = transaction.executeAs(person, work)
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
    fun accessLog(outbox: Outbox): AccessLog {
        val trail =
            AuditTrail(TimeSource.system()) {
                outbox.append(OutboxEvent(it.id, it.tenantId, it.stream, it.key, it.type, it.payload))
            }
        return AccessLog { tenant, actor, what, appointment, client ->
            val details = mapOf("personId" to "$client")
            trail.record(
                AuditRecord(
                    tenant,
                    actor,
                    "$what.read",
                    "appointment",
                    "$appointment",
                    details,
                    AuditCategory.ACCESS,
                ),
            )
        }
    }
}

/** Publishes to `vivara.video-sessions.appointment.v1`, keyed by appointment. */
@Component
class OutboxAppointmentEvents(
    private val outbox: Outbox,
) : AppointmentEvents {
    private val codec = AvroEventCodec.load("events/appointment-changed/v1")

    override fun changed(
        tenant: TenantId,
        appointment: Appointment,
        change: Change,
        by: ActorId?,
        at: Instant,
    ) {
        val payload =
            GenericRecordBuilder(codec.schema)
                .set("appointmentId", "${appointment.id}")
                .set("revision", appointment.revision)
                .set("change", change.name)
                .set("professionalId", "${appointment.professional.id}")
                .set("clientId", "${appointment.client.id}")
                .set("changedBy", by?.toString())
                .set("title", appointment.title.value)
                .set("timeZone", appointment.zone.id)
                .set("startsAt", appointment.startsAt.toEpochMilli())
                .set("endsAt", appointment.endsAt.toEpochMilli())
                .set("occurredAt", at.toEpochMilli())
                .build()
        outbox.append(
            OutboxEvent(
                id = UuidV7.generate(),
                tenantId = tenant,
                stream = "video-sessions.appointment.v1",
                key = "${appointment.id}",
                type = "AppointmentChanged",
                payload = codec.encode(payload),
            ),
        )
    }
}
