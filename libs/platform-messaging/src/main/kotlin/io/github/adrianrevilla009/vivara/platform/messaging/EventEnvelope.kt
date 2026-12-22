package io.github.adrianrevilla009.vivara.platform.messaging

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import org.apache.kafka.clients.consumer.ConsumerRecord
import java.util.UUID

/** An event as consumers see it: metadata from the headers, payload still encoded. */
class EventEnvelope(
    val id: UUID,
    val tenantId: TenantId,
    val type: String,
    val payload: ByteArray,
)

/** A message that can never be handled, so retrying is pointless. */
class MalformedEventException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/** Header names; the outbox connector writes them (see the connector template in `deploy/`). */
object EventHeaders {
    const val ID = "id"
    const val TENANT = "tenant_id"
    const val TYPE = "type"
}

fun ConsumerRecord<*, ByteArray?>.toEnvelope(): EventEnvelope =
    EventEnvelope(
        id = uuidHeader(EventHeaders.ID),
        tenantId = TenantId(uuidHeader(EventHeaders.TENANT)),
        type = header(EventHeaders.TYPE),
        payload = value() ?: throw MalformedEventException("The event has no payload"),
    )

private fun ConsumerRecord<*, *>.header(name: String): String =
    headers().lastHeader(name)?.value()?.decodeToString()
        ?: throw MalformedEventException("The event has no $name header")

private fun ConsumerRecord<*, *>.uuidHeader(name: String): UUID =
    try {
        parseUuid(header(name))
    } catch (failure: IllegalArgumentException) {
        throw MalformedEventException("The $name header is not a UUID", failure)
    }
