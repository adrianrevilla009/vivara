package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.notification.application.Attempts
import io.github.adrianrevilla009.vivara.notification.application.Failure
import io.github.adrianrevilla009.vivara.notification.application.Messages
import io.github.adrianrevilla009.vivara.notification.application.Queue
import io.github.adrianrevilla009.vivara.notification.domain.BookingId
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.Kind
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Duration
import java.time.Instant

@Repository
class JdbcQueue(
    private val jdbc: JdbcClient,
    private val transaction: TenantTransaction,
) : Queue {
    override fun due(
        channel: Channel,
        now: Instant,
        limit: Int,
    ): List<Pair<TenantId, MessageId>> =
        transaction.executeAcrossTenants(Actor.System) {
            jdbc
                .sql(
                    """
                    SELECT tenant_id, id FROM message
                    WHERE channel = :channel AND state = 'PENDING' AND next_at <= :now ORDER BY next_at LIMIT :limit
                    """.trimIndent(),
                ).param("channel", channel.name)
                .param("now", now.sql())
                .param("limit", limit)
                .query { row, _ -> TenantId(row.uuid("tenant_id")) to MessageId(row.uuid("id")) }
                .list()
        }

    override fun failed(
        operator: Actor.Operator,
        before: MessageId?,
        limit: Int,
    ): List<Failure> =
        transaction.executeAcrossTenants(operator) {
            jdbc
                .sql(
                    """
                    SELECT * FROM message WHERE state = 'FAILED' AND (:before::uuid IS NULL OR id < :before::uuid)
                    ORDER BY id DESC LIMIT :limit
                    """.trimIndent(),
                ).param("before", before?.value)
                .param("limit", limit)
                .query { row, _ -> Failure(row.toMessage(), row.getString("reason")) }
                .list()
        }

    override fun tenantOf(
        operator: Actor.Operator,
        id: MessageId,
    ): TenantId? =
        transaction
            .executeAcrossTenants(operator) {
                jdbc
                    .sql("SELECT tenant_id FROM message WHERE id = :id")
                    .param("id", id.value)
                    .query { row, _ -> TenantId(row.uuid("tenant_id")) }
                    .list()
            }.singleOrNull()

    override fun withOld(end: Instant): List<TenantId> =
        transaction.executeAcrossTenants(Actor.System) {
            jdbc
                .sql("SELECT DISTINCT tenant_id FROM message WHERE starts_at < :end")
                .param("end", end.sql())
                .query { row, _ -> TenantId(row.uuid("tenant_id")) }
                .list()
        }
}

@Repository
@Suppress("TooManyFunctions") // the steps of a message
class JdbcMessages(
    private val jdbc: JdbcClient,
) : Messages,
    Attempts {
    override fun isNews(
        booking: BookingId,
        revision: Long,
        until: Instant,
    ): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO booking (tenant_id, booking_id, revision, until) VALUES ($TENANT, :id, :revision, :until)
                ON CONFLICT (tenant_id, booking_id) DO UPDATE SET revision = excluded.revision, until = excluded.until
                WHERE excluded.revision > booking.revision
                """.trimIndent(),
            ).param("id", booking.value)
            .param("revision", revision)
            .param("until", until.sql())
            .update() == 1

    override fun add(message: Message) {
        jdbc
            .sql(
                """
                INSERT INTO message (id, tenant_id, person_id, booking_id, kind, channel, class_name, place, time_zone,
                  starts_at, due_at, next_at, state)
                VALUES (:id, $TENANT, :person, :booking, :kind, :channel, :name, :place, :zone,
                  :starts, :due, :due, :state)
                """.trimIndent(),
            ).param("id", message.id.value)
            .param("person", message.reader.person.value)
            .param("booking", message.booking.value)
            .param("kind", message.kind.name)
            .param("channel", message.channel.name)
            .param("name", message.about.name)
            .param("place", message.about.place)
            .param("zone", message.about.zone.id)
            .param("starts", message.about.startsAt.sql())
            .param("due", message.dueAt.sql())
            .param("state", message.state.name)
            .update()
    }

    override fun cancel(booking: BookingId) {
        jdbc
            .sql(
                "UPDATE message SET state = 'CANCELLED' WHERE booking_id = :booking AND state IN ('PENDING', 'FAILED')",
            ).param("booking", booking.value)
            .update()
    }

    override fun cancelAll(reader: Reader) {
        jdbc
            .sql("UPDATE message SET state = 'CANCELLED' WHERE person_id = :person AND state IN ('PENDING', 'FAILED')")
            .param("person", reader.person.value)
            .update()
    }

    override fun moveReminders(
        reader: Reader,
        before: Duration,
        now: Instant,
    ) {
        jdbc
            .sql(
                """
                UPDATE message SET due_at = starts_at - :before * interval '1 minute',
                  next_at = starts_at - :before * interval '1 minute'
                WHERE person_id = :person AND kind IN (:reminders) AND state = 'PENDING' AND attempts = 0
                  AND due_at > :now
                """.trimIndent(),
            ).param("before", before.toMinutes())
            .param("reminders", Kind.entries.filter { it.isReminder }.map { it.name })
            .param("person", reader.person.value)
            .param("now", now.sql())
            .update()
    }

    override fun claim(
        id: MessageId,
        now: Instant,
        until: Instant,
    ): Message? =
        jdbc
            .sql(
                """
                UPDATE message SET next_at = :until, attempts = attempts + 1
                WHERE id = :id AND state = 'PENDING' AND next_at <= :now RETURNING *
                """.trimIndent(),
            ).param("id", id.value)
            .param("now", now.sql())
            .param("until", until.sql())
            .query { row, _ -> row.toMessage() }
            .optional()
            .orElse(null)

    override fun postpone(
        id: MessageId,
        until: Instant,
    ) = change(id, "next_at = :until, attempts = attempts - 1", "until" to until.sql())

    override fun failed(
        id: MessageId,
        reason: String,
        next: Instant?,
    ) = if (next == null) {
        change(id, "state = 'FAILED', reason = :reason", "reason" to reason)
    } else {
        change(id, "next_at = :next, reason = :reason", "next" to next.sql(), "reason" to reason)
    }

    override fun sent(
        id: MessageId,
        now: Instant,
    ) = change(id, "state = 'SENT', reason = NULL, sent_at = :now", "now" to now.sql())

    override fun skip(id: MessageId) = change(id, "state = 'SKIPPED'")

    /** Only while it is pending: a booking may be cancelled during the attempt. */
    private fun change(
        id: MessageId,
        what: String,
        vararg values: Pair<String, Any>,
    ) {
        jdbc
            .sql("UPDATE message SET $what WHERE id = :id AND state = 'PENDING'")
            .param("id", id.value)
            .params(values.toMap())
            .update()
    }

    override fun retry(
        id: MessageId,
        now: Instant,
    ): Boolean =
        jdbc
            .sql(
                """
                UPDATE message SET state = 'PENDING', attempts = 0, next_at = :now
                WHERE id = :id AND state = 'FAILED'
                """.trimIndent(),
            ).param("id", id.value)
            .param("now", now.sql())
            .update() == 1

    override fun deleteOld(end: Instant) {
        jdbc.sql("DELETE FROM message WHERE starts_at < :end").param("end", end.sql()).update()
        jdbc.sql("DELETE FROM booking WHERE until < :end").param("end", end.sql()).update()
    }
}
