package io.github.adrianrevilla009.vivara.videosessions.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** When a professional works on one day of every week. */
data class Hours(
    val day: DayOfWeek,
    val from: LocalTime,
    val to: LocalTime,
) {
    init {
        require(from < to) { "Hours end after they begin, on the same day" }
    }

    fun overlaps(other: Hours) = day == other.day && from < other.to && other.from < to
}

/** A time that is taken. */
data class Busy(
    val from: Instant,
    val to: Instant,
)

/** What a professional offers, and when. */
data class Offer(
    val professional: Person,
    val title: Label,
    val length: Duration,
    /** Kept free after each appointment. */
    val pause: Duration,
    val zone: ZoneId,
    val hours: List<Hours>,
    val questions: List<Question>,
) {
    init {
        require(length in SHORTEST..LONGEST) { "An appointment takes 10 minutes to 3 hours" }
        require(pause in Duration.ZERO..LONGEST_PAUSE) { "A pause takes up to an hour" }
        require(hours.size <= MOST_HOURS && questions.size <= MOST_QUESTIONS) { "Too many hours or questions" }
        require(hours.withIndex().none { (i, one) -> hours.drop(i + 1).any(one::overlaps) }) { "Hours overlap" }
    }

    /**
     * Beginnings that can be booked at [now] beside what is [busy]. Hours are those of the clocks where the
     * professional works, so nothing is offered at a time that a clock change skips.
     */
    fun slots(
        busy: List<Busy>,
        now: Instant,
    ): List<Instant> {
        val first = now + NOTICE
        val last = now + AHEAD
        val today = now.atZone(zone).toLocalDate()
        return generateSequence(today) { it.plusDays(1) }
            .takeWhile { it <= last.atZone(zone).toLocalDate() }
            .flatMap(::beginnings)
            .filter { start -> start in first..last && busy.none { overlaps(start, it) } }
            .toList()
    }

    private fun beginnings(date: LocalDate): List<Instant> =
        hours.filter { it.day == date.dayOfWeek }.sortedBy { it.from }.flatMap { open ->
            val end = date.atTime(open.to).atZone(zone).toInstant()
            generateSequence(date.atTime(open.from).atZone(zone).toInstant()) { it + length + pause }
                .takeWhile { it + length <= end }
        }

    /** The pause counts on both sides: after this one and after the one before it. */
    private fun overlaps(
        start: Instant,
        busy: Busy,
    ) = start < busy.to + pause && busy.from < start + length + pause

    fun appointment(
        id: AppointmentId,
        client: Person,
        startsAt: Instant,
    ) = Appointment(id, professional, client, title, zone, startsAt, startsAt + length, questions)

    companion object {
        private val SHORTEST = Duration.ofMinutes(10)
        private val LONGEST = Duration.ofHours(3)
        private val LONGEST_PAUSE = Duration.ofHours(1)
        const val MOST_HOURS = 28
        const val MOST_QUESTIONS = 10

        /** Nobody finds a client in their room without a warning. */
        val NOTICE: Duration = Duration.ofHours(1)
        val AHEAD: Duration = Duration.ofDays(28)
    }
}
