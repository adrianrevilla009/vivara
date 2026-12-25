package io.github.adrianrevilla009.vivara.platform.privacy

import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener

/** Erases a person in this service whenever they are to be erased, and says so. */
class ErasureListener(
    private val service: String,
    private val data: ErasableData,
    private val time: TimeSource = TimeSource.system(),
) {
    private val ids = UuidV7(time)

    @KafkaListener(topics = [TOPIC], groupId = "\${spring.application.name}-erasure")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val request = PrivacyMessages.readRequest(record.value())
        val answer = ErasureAnswer(request.erasure, request.person, service, request.round)
        data.erase(request.person, PrivacyMessages.answer(ids.next(), answer, time.now()))
    }

    companion object {
        const val TOPIC = "vivara.${PrivacyMessages.REQUESTS}"
    }
}
