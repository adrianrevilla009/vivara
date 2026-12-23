package io.github.adrianrevilla009.vivara.booking.adapters.outbound

import io.github.adrianrevilla009.vivara.booking.domain.BookingRules
import io.github.adrianrevilla009.vivara.booking.domain.Capacity
import io.github.adrianrevilla009.vivara.booking.domain.Instructor
import io.github.adrianrevilla009.vivara.booking.domain.Label
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** The tenant of the transaction, which the policies of the tables compare with too. */
internal const val TENANT = "current_setting('app.tenant_id')::uuid"

internal fun ResultSet.uuid(column: String): UUID = getObject(column, UUID::class.java)

internal fun ResultSet.uuidOrNull(column: String): UUID? = getObject(column, UUID::class.java)

internal fun ResultSet.instant(column: String): Instant = getTimestamp(column).toInstant()

internal fun ResultSet.label(column: String): Label = checkNotNull(Label.of(getString(column))) { "A stored name" }

internal fun ResultSet.capacity(column: String): Capacity =
    checkNotNull(Capacity.of(getInt(column))) { "A stored capacity" }

internal fun ResultSet.rules() =
    BookingRules(
        Duration.ofMinutes(getLong("opens_minutes")),
        Duration.ofMinutes(getLong("cancel_minutes")),
        getInt("waitlist"),
        getInt("credits"),
    )

internal fun ResultSet.instructor(): Instructor? =
    uuidOrNull("instructor_id")?.let { Instructor(ActorId(it), label("instructor_name")) }

internal fun BookingRules.columns() =
    mapOf(
        "opens" to opensBefore.toMinutes(),
        "cancel" to cancelBefore.toMinutes(),
        "waitlist" to waitlist,
        "credits" to credits,
    )

internal fun Instructor?.columns() = mapOf("instructor" to this?.person?.value, "instructorName" to this?.name?.value)

internal fun Instant.sql(): Timestamp = Timestamp.from(this)
