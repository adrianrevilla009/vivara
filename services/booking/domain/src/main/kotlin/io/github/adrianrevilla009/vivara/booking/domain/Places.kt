package io.github.adrianrevilla009.vivara.booking.domain

import java.time.DateTimeException
import java.time.ZoneId

/** What staff call a place or a class: 1 to [MAX_LENGTH] characters without control characters. */
@JvmInline
value class Label private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        const val MAX_LENGTH = 80

        /** Null when [text] is not a usable name; surrounding spaces are removed. */
        fun of(text: String): Label? {
            val name = text.trim()
            val fits = name.isNotEmpty() && name.codePointCount(0, name.length) <= MAX_LENGTH
            return if (fits && text.none(Char::isISOControl)) Label(name) else null
        }
    }
}

/** How many people fit. */
@JvmInline
value class Capacity private constructor(
    val value: Int,
) {
    override fun toString(): String = value.toString()

    companion object {
        const val MOST = 500

        fun of(value: Int): Capacity? = if (value in 1..MOST) Capacity(value) else null
    }
}

/** Parses an IANA name such as `Europe/Madrid`; offsets like `+02:00` are no zones of a place. */
fun timeZoneOf(name: String): ZoneId? =
    try {
        ZoneId.of(name).takeIf { name in ZoneId.getAvailableZoneIds() }
    } catch (_: DateTimeException) {
        null
    }

/** A site of the tenant. Its classes happen in its time zone. */
data class Location(
    val id: LocationId,
    val name: Label,
    val zone: ZoneId,
)

/** Where one class at a time takes place: a room, a court or an area. */
data class Room(
    val id: RoomId,
    val location: LocationId,
    val name: Label,
    val capacity: Capacity,
)
