package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.notification.domain.BookingId
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.ClassFacts
import io.github.adrianrevilla009.vivara.notification.domain.Kind
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.MessageState
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** The tenant of the transaction, which the policies of the tables compare with too. */
internal const val TENANT = "current_setting('app.tenant_id')::uuid"

internal fun ResultSet.uuid(column: String): UUID = getObject(column, UUID::class.java)

internal fun ResultSet.instant(column: String): Instant = getTimestamp(column).toInstant()

internal fun Instant.sql(): Timestamp = Timestamp.from(this)

internal fun ResultSet.toMessage() =
    Message(
        id = MessageId(uuid("id")),
        reader = Reader(TenantId(uuid("tenant_id")), ActorId(uuid("person_id"))),
        booking = BookingId(uuid("booking_id")),
        kind = Kind.valueOf(getString("kind")),
        channel = Channel.valueOf(getString("channel")),
        about =
            ClassFacts(
                getString("class_name"),
                getString("place"),
                ZoneId.of(getString("time_zone")),
                instant("starts_at"),
            ),
        dueAt = instant("due_at"),
        state = MessageState.valueOf(getString("state")),
        attempts = getInt("attempts"),
    )
