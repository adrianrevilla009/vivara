package io.github.adrianrevilla009.vivara.training.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Weeks in a row with a workout. The week that runs does not break it before it is over. */
data class Streak(
    val weeks: Int,
    val thisWeek: Int,
) {
    companion object {
        fun of(
            days: List<LocalDate>,
            today: LocalDate,
        ): Streak {
            val counts = days.filter { it <= today }.groupingBy { it.monday() }.eachCount()
            val now = today.monday()
            val last = if (now in counts) now else now.minusWeeks(1)
            val weeks = generateSequence(last) { it.minusWeeks(1) }.takeWhile { it in counts }.count()
            return Streak(weeks, counts[now] ?: 0)
        }

        private fun LocalDate.monday() = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }
}
