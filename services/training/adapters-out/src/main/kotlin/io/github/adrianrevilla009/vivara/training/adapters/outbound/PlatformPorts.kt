package io.github.adrianrevilla009.vivara.training.adapters.outbound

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
import io.github.adrianrevilla009.vivara.training.application.CommandLog
import io.github.adrianrevilla009.vivara.training.application.Refusal
import io.github.adrianrevilla009.vivara.training.application.Trail
import io.github.adrianrevilla009.vivara.training.application.TrainingEvents
import io.github.adrianrevilla009.vivara.training.application.Work
import io.github.adrianrevilla009.vivara.training.domain.Record
import io.github.adrianrevilla009.vivara.training.domain.Source
import io.github.adrianrevilla009.vivara.training.domain.Workout
import org.apache.avro.generic.GenericData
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
    fun trail(outbox: Outbox): Trail {
        val trail =
            AuditTrail(TimeSource.system()) {
                outbox.append(OutboxEvent(it.id, it.tenantId, it.stream, it.key, it.type, it.payload))
            }
        return Trail { tenant, reader ->
            trail.record(
                AuditRecord(tenant, reader, "training.read", "assignments", "all", category = AuditCategory.ACCESS),
            )
        }
    }
}

/** Publishes to `vivara.training.workout.v1`, keyed by person. */
@Component
class OutboxTrainingEvents(
    private val outbox: Outbox,
) : TrainingEvents {
    private val logged = AvroEventCodec.load("events/workout-logged/v1")
    private val best = AvroEventCodec.load("events/record-set/v1")

    override fun logged(
        tenant: TenantId,
        workout: Workout,
        at: Instant,
    ) {
        val payload =
            GenericRecordBuilder(logged.schema)
                .set("workoutId", "${workout.id}")
                .set("personId", "${workout.person}")
                .set("on", workout.on.toEpochDay().toInt())
                .set("imported", workout.source != Source.MANUAL)
                .set("occurredAt", at.toEpochMilli())
                .build()
        append(tenant, workout.person, "WorkoutLogged", logged, payload)
    }

    override fun best(
        tenant: TenantId,
        person: ActorId,
        record: Record,
        at: Instant,
    ) {
        val payload =
            GenericRecordBuilder(best.schema)
                .set("workoutId", "${record.workout}")
                .set("personId", "$person")
                .set("exerciseId", "${record.mark.exercise}")
                .set("on", record.on.toEpochDay().toInt())
                .set("occurredAt", at.toEpochMilli())
                .build()
        append(tenant, person, "RecordSet", best, payload)
    }

    private fun append(
        tenant: TenantId,
        person: ActorId,
        type: String,
        codec: AvroEventCodec,
        payload: GenericData.Record,
    ) = outbox.append(
        OutboxEvent(UuidV7.generate(), tenant, "training.workout.v1", "$person", type, codec.encode(payload)),
    )
}
