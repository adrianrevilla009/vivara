package io.github.adrianrevilla009.vivara.booking.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.util.UUID

@JvmInline
value class LocationId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): LocationId = LocationId(parseUuid(text))
    }
}

@JvmInline
value class RoomId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): RoomId = RoomId(parseUuid(text))
    }
}

@JvmInline
value class ClassTypeId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): ClassTypeId = ClassTypeId(parseUuid(text))
    }
}

@JvmInline
value class WeeklyClassId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): WeeklyClassId = WeeklyClassId(parseUuid(text))
    }
}

@JvmInline
value class SessionId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): SessionId = SessionId(parseUuid(text))
    }
}

@JvmInline
value class BookingId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): BookingId = BookingId(parseUuid(text))
    }
}
