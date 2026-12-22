package io.github.adrianrevilla009.vivara.queryservice.domain

import java.time.LocalDate

/** What was eaten on a day, as the nutrition service added it up. */
data class DiaryDay(
    val date: LocalDate,
    /** The highest is the truth. */
    val revision: Long,
    val entries: Int,
    val totals: Nutrients,
    /** Nutrients that some entries say nothing about. */
    val incomplete: Set<NutrientKey>,
)

/** What somebody wants to eat each day from a date on. */
data class Target(
    val from: LocalDate,
    val revision: Long,
    /** Null when it was removed. */
    val goal: Nutrients?,
)

/** A first and a last day, at most a year apart. */
data class Period(
    val from: LocalDate,
    val to: LocalDate,
) {
    init {
        require(from <= to) { "A period ends after it begins" }
        require(to < from.plusDays(MOST_DAYS)) { "A period has at most $MOST_DAYS days" }
    }

    companion object {
        const val MOST_DAYS = 366L
    }
}

data class ComparedDay(
    val day: DiaryDay,
    val goal: Nutrients?,
)

/** A period at a glance. Days without entries are left out: nothing logged is not nothing eaten. */
class Overview(
    days: List<DiaryDay>,
    targets: List<Target>,
) {
    val days: List<ComparedDay>
    val average: Nutrients

    /** Nutrients of [average] that some of the days know only in part, or not at all. */
    val incomplete: Set<NutrientKey>

    init {
        val goals = targets.filter { it.goal != null }.sortedBy { it.from }
        this.days =
            days.filter { it.entries > 0 }.sortedBy { it.date }.map { day ->
                ComparedDay(day, goals.lastOrNull { it.from <= day.date }?.goal)
            }
        average = Nutrients.averageOf(this.days.map { it.day.totals })
        incomplete =
            average.amounts.keys
                .filter { key -> this.days.any { key in it.day.incomplete || key !in it.day.totals.amounts } }
                .toSet()
    }
}
