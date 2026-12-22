package io.github.adrianrevilla009.vivara.platform.outbox

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.opentelemetry.api.trace.Span
import org.springframework.jdbc.core.JdbcOperations
import java.util.UUID

/**
 * An event to publish. [stream] picks the topic (`vivara.<stream>`), for
 * example `billing.invoice.v1`; events with the same [key] stay in order.
 */
class OutboxEvent(
    val id: UUID,
    val tenantId: TenantId,
    val stream: String,
    val key: String,
    val type: String,
    val payload: ByteArray,
)

/**
 * Writes events in the caller's transaction. The row is deleted at once:
 * Debezium reads the insert from the write-ahead log, so the table stays
 * empty (ADR 0007).
 */
class Outbox(
    private val jdbc: JdbcOperations,
) {
    fun append(event: OutboxEvent) {
        jdbc.update(
            INSERT,
            event.id,
            event.tenantId.value,
            event.stream,
            event.key,
            event.type,
            event.payload,
            currentTraceparent(),
        )
        jdbc.update("DELETE FROM outbox WHERE id = ?", event.id)
    }

    private fun currentTraceparent(): String? =
        Span
            .current()
            .spanContext
            .takeIf { it.isValid }
            ?.let { "00-${it.traceId}-${it.spanId}-${it.traceFlags.asHex()}" }

    private companion object {
        const val INSERT =
            "INSERT INTO outbox (id, tenant_id, aggregatetype, aggregateid, type, payload, traceparent) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)"
    }
}
