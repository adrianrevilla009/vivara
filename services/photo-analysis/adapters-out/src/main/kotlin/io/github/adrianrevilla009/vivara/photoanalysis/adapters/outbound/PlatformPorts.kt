package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.AnalysisEvents
import io.github.adrianrevilla009.vivara.photoanalysis.application.CommandLog
import io.github.adrianrevilla009.vivara.photoanalysis.application.Refusal
import io.github.adrianrevilla009.vivara.photoanalysis.application.Work
import io.github.adrianrevilla009.vivara.photoanalysis.domain.AnalysisId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Correction
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyStore
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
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
}

/** Publishes to `vivara.photo-analysis.analysis.v1`, keyed by analysis. */
@Component
class OutboxAnalysisEvents(
    private val outbox: Outbox,
) : AnalysisEvents {
    private val analyzed = AvroEventCodec.load("events/food-analyzed/v1")
    private val corrected = AvroEventCodec.load("events/analysis-corrected/v1")

    override fun analyzed(
        tenant: TenantId,
        id: AnalysisId,
        kind: Kind,
        reading: Reading,
        at: Instant,
    ) {
        val event =
            GenericRecordBuilder(analyzed.schema)
                .set("analysisId", "$id")
                .set("kind", kind.name)
                .set("model", reading.model)
                .set("prompt", reading.prompt)
                .set("candidates", reading.candidates.size)
                .set("millis", reading.effort.millis)
                .set("tokensIn", reading.effort.tokensIn)
                .set("tokensOut", reading.effort.tokensOut)
                .set("costMicros", reading.effort.cost.value)
                .set("occurredAt", at.toEpochMilli())
                .build()
        append(tenant, id, "FoodAnalyzed", analyzed.encode(event))
    }

    override fun corrected(
        tenant: TenantId,
        id: AnalysisId,
        reading: Reading,
        correction: Correction,
        at: Instant,
    ) {
        val event =
            GenericRecordBuilder(corrected.schema)
                .set("analysisId", "$id")
                .set("model", reading.model)
                .set("prompt", reading.prompt)
                .set("right", correction.right)
                .set("changed", correction.changed)
                .set("wrong", correction.wrong)
                .set("missed", correction.missed)
                .set("gramsOff", correction.gramsOff)
                .set("occurredAt", at.toEpochMilli())
                .build()
        append(tenant, id, "AnalysisCorrected", corrected.encode(event))
    }

    private fun append(
        tenant: TenantId,
        id: AnalysisId,
        type: String,
        payload: ByteArray,
    ) = outbox.append(OutboxEvent(UuidV7.generate(), tenant, "photo-analysis.analysis.v1", "$id", type, payload))
}
