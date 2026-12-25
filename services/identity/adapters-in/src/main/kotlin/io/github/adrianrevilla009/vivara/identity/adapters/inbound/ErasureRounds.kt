package io.github.adrianrevilla009.vivara.identity.adapters.inbound

import io.github.adrianrevilla009.vivara.identity.application.EraseAccounts
import io.github.adrianrevilla009.vivara.identity.domain.ErasureId
import io.github.adrianrevilla009.vivara.platform.privacy.PrivacyMessages
import io.opentelemetry.api.GlobalOpenTelemetry
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class Scheduling

/** Hears which services are done, and asks again until all are. */
@Component
class ErasureRounds(
    private val accounts: EraseAccounts,
) {
    @Volatile
    private var late = 0L

    init {
        // The OpenTelemetry agent takes it to Prometheus, as `vivara_identity_erasures_late`.
        GlobalOpenTelemetry
            .getMeter("vivara.identity")
            .gaugeBuilder("vivara.identity.erasures.late")
            .ofLongs()
            .setDescription("Accounts that should be deleted by now and are not")
            .buildWithCallback { it.record(late) }
    }

    @KafkaListener(topics = [TOPIC], groupId = "identity-erasure-answers")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val answer = PrivacyMessages.readAnswer(record.value())
        accounts.answered(answer.person, ErasureId(answer.erasure), answer.service, answer.round)
    }

    @Scheduled(fixedDelayString = "\${vivara.erasure.every}")
    fun goOn() {
        late = accounts.goOn().toLong()
    }

    companion object {
        const val TOPIC = "vivara.${PrivacyMessages.ANSWERS}"
    }
}
