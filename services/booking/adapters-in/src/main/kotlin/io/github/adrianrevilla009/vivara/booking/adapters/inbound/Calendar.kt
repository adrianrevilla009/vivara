package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.TimetableEntry
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
private const val LONGEST_LINE = 75

/** The classes somebody has a seat in, as iCalendar (RFC 5545). */
internal fun calendarOf(
    entries: List<TimetableEntry>,
    now: Instant,
): String {
    val events =
        entries.filter { it.mine?.status == BookingStatus.BOOKED }.flatMap { entry ->
            val session = entry.session
            listOf(
                "BEGIN:VEVENT",
                "UID:${entry.mine?.id}@vivara",
                "DTSTAMP:${TIME.format(now)}",
                "DTSTART:${TIME.format(session.startsAt)}",
                "DTEND:${TIME.format(session.endsAt)}",
                "SUMMARY:${escaped("${session.name}")}",
                "LOCATION:${escaped("${session.place}")}",
                "END:VEVENT",
            )
        }
    val lines = listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Vivara//Classes//EN") + events + "END:VCALENDAR"
    return lines.joinToString("") { folded(it) + "\r\n" }
}

private fun escaped(text: String) = text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")

/** Lines longer than 75 bytes go on in the next one, after a space; no character is split. */
private fun folded(line: String): String {
    val result = StringBuilder()
    var length = 0
    line.codePoints().forEach { point ->
        val character = String(Character.toChars(point))
        val size = character.toByteArray().size
        if (length + size > LONGEST_LINE) {
            result.append("\r\n ")
            length = 1
        }
        result.append(character)
        length += size
    }
    return result.toString()
}
