package io.github.adrianrevilla009.vivara.queryservice.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import io.github.adrianrevilla009.vivara.queryservice.application.FollowNutrition
import io.github.adrianrevilla009.vivara.queryservice.domain.DiaryDay
import io.github.adrianrevilla009.vivara.queryservice.domain.NutrientKey
import io.github.adrianrevilla009.vivara.queryservice.domain.Nutrients
import io.github.adrianrevilla009.vivara.queryservice.domain.Target
import org.apache.avro.generic.GenericRecord
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.LocalDate

/** The highest revision counts, whatever the order of the events, so no list of handled events is needed. */
@Component
class NutritionListener(
    private val nutrition: FollowNutrition,
) {
    private val days = AvroEventCodec.load("events/diary-day-changed/v1")
    private val targets = AvroEventCodec.load("events/target-changed/v1")

    @KafkaListener(topics = [DAYS, TARGETS], groupId = "query-service-nutrition")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        when (envelope.type) {
            "DiaryDayChanged" -> {
                val (person, day) = usable(days.decode(envelope.payload)) { it.person() to it.toDay() }
                nutrition.day(envelope.tenantId, person, day)
            }

            "TargetChanged" -> {
                val (person, target) = usable(targets.decode(envelope.payload)) { it.person() to it.toTarget() }
                nutrition.target(envelope.tenantId, person, target)
            }
        }
    }

    /** The cause stays out: its message may repeat what somebody ate. */
    private fun <T : Any> usable(
        event: GenericRecord,
        read: (GenericRecord) -> T,
    ): T =
        runCatching { read(event) }
            .getOrElse {
                throw MalformedEventException(
                    "The event has a value that is not valid: ${it::class.simpleName}",
                )
            }

    private fun GenericRecord.person() = ActorId.parse(this["personId"].toString())

    private fun GenericRecord.toDay() =
        DiaryDay(
            LocalDate.parse(this["date"].toString()),
            this["revision"] as Long,
            this["entries"] as Int,
            nutrients(this["totals"] as Map<*, *>),
            (this["incomplete"] as List<*>).map { NutrientKey("$it") }.toSet(),
        )

    private fun GenericRecord.toTarget() =
        Target(
            LocalDate.parse(this["validFrom"].toString()),
            this["revision"] as Long,
            (this["nutrients"] as Map<*, *>?)?.let(::nutrients),
        )

    private fun nutrients(amounts: Map<*, *>) =
        Nutrients(amounts.entries.associate { (key, amount) -> NutrientKey("$key") to BigDecimal("$amount") })

    companion object {
        const val DAYS = "vivara.nutrition.diary.v1"
        const val TARGETS = "vivara.nutrition.target.v1"
    }
}
