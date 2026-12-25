package io.github.adrianrevilla009.vivara.platform.privacy

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import org.apache.avro.Schema
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericRecord
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.avro.message.BinaryMessageDecoder
import org.apache.avro.message.BinaryMessageEncoder
import java.time.Instant
import java.util.UUID

/** Round 2 repeats round 1, for what arrived while that one was under way. */
data class ErasureRequest(
    val erasure: UUID,
    val person: ActorId,
    val round: Int,
)

data class ErasureAnswer(
    val erasure: UUID,
    val person: ActorId,
    val service: String,
    val round: Int,
)

/** An encoded event, ready for the outbox. Its tenant is the platform. */
class PrivacyMessage(
    val id: UUID,
    val stream: String,
    val key: String,
    val type: String,
    val payload: ByteArray,
)

/** The message can never be read, so trying again is pointless. */
class UnreadablePrivacyMessage(
    cause: Throwable,
) : RuntimeException("The payload is not the event it should be", cause)

/** Writes and reads the two events between the service that takes the request and all the others. */
object PrivacyMessages {
    const val REQUESTS = "privacy.erasure.v1"
    const val ANSWERS = "privacy.answer.v1"

    private val requested = Codec("erasure-requested")
    private val erased = Codec("person-erased")

    fun request(
        id: UUID,
        request: ErasureRequest,
        at: Instant,
    ) = PrivacyMessage(
        id,
        REQUESTS,
        "${request.person}",
        requested.schema.name,
        requested.encode(
            "erasureId" to "${request.erasure}",
            "personId" to "${request.person}",
            "round" to request.round,
            "occurredAt" to at.toEpochMilli(),
        ),
    )

    fun answer(
        id: UUID,
        answer: ErasureAnswer,
        at: Instant,
    ) = PrivacyMessage(
        id,
        ANSWERS,
        "${answer.person}",
        erased.schema.name,
        erased.encode(
            "erasureId" to "${answer.erasure}",
            "personId" to "${answer.person}",
            "service" to answer.service,
            "round" to answer.round,
            "occurredAt" to at.toEpochMilli(),
        ),
    )

    fun readRequest(payload: ByteArray?): ErasureRequest =
        requested.decode(payload) {
            ErasureRequest(it.id("erasureId"), ActorId(it.id("personId")), it["round"] as Int)
        }

    fun readAnswer(payload: ByteArray?): ErasureAnswer =
        erased.decode(payload) {
            ErasureAnswer(it.id("erasureId"), ActorId(it.id("personId")), it["service"].toString(), it["round"] as Int)
        }

    private fun GenericRecord.id(field: String) = UUID.fromString(this[field].toString())

    private class Codec(
        event: String,
    ) {
        val schema: Schema =
            checkNotNull(PrivacyMessages::class.java.getResource("/platform-privacy/$event/v1/1.avsc"))
                .openStream()
                .use(Schema.Parser()::parse)
        private val encoder = BinaryMessageEncoder<GenericRecord>(GenericData.get(), schema)
        private val decoder = BinaryMessageDecoder<GenericRecord>(GenericData.get(), schema)

        fun encode(vararg fields: Pair<String, Any>): ByteArray {
            val record = GenericRecordBuilder(schema)
            fields.forEach { (name, value) -> record.set(name, value) }
            val buffer = encoder.encode(record.build())
            return ByteArray(buffer.remaining()).also(buffer::get)
        }

        fun <T> decode(
            payload: ByteArray?,
            read: (GenericRecord) -> T,
        ): T =
            runCatching { read(decoder.decode(requireNotNull(payload))) }
                .getOrElse { throw UnreadablePrivacyMessage(it) }
    }
}
