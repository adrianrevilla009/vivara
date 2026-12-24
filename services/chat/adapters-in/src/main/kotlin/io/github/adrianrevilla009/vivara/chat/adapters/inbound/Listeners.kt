package io.github.adrianrevilla009.vivara.chat.adapters.inbound

import io.github.adrianrevilla009.vivara.chat.application.KnowPeople
import io.github.adrianrevilla009.vivara.chat.application.Standing
import io.github.adrianrevilla009.vivara.chat.application.TellWhoWaits
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import org.apache.avro.generic.GenericRecord
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Instant

/** Follows who comes, goes and changes their role. Only the newest event about a person counts. */
@Component
class MembershipListener(
    private val know: KnowPeople,
) {
    private val codec = AvroEventCodec.load("events/membership-changed/v1")

    @KafkaListener(topics = [TOPIC], groupId = "chat-members")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "MembershipChanged") return
        val event = codec.decode(envelope.payload)
        know.follow(
            envelope.tenantId,
            event.person(),
            here = event["change"].toString() != "REMOVED",
            event["role"].toString().standing(),
            Instant.ofEpochMilli(event["occurredAt"] as Long),
        )
    }

    /** Only administrators hold `chat:moderate`. */
    private fun String.standing() =
        when (this) {
            "ADMIN" -> Standing.MODERATOR
            "CLIENT" -> Standing.CLIENT
            else -> Standing.TEAM
        }

    private fun GenericRecord.person() =
        try {
            ActorId.parse(get("personId").toString())
        } catch (failure: IllegalArgumentException) {
            throw MalformedEventException("The event names no person", failure)
        }

    companion object {
        const val TOPIC = "vivara.tenant.membership.v1"
    }
}

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class Scheduling

@Component
class TellSchedule(
    private val tell: TellWhoWaits,
) {
    @Scheduled(fixedDelayString = "\${vivara.tell.every:PT5S}")
    fun tell() = tell.tell()
}
