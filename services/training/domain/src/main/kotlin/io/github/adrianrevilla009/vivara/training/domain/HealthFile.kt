package io.github.adrianrevilla009.vivara.training.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.TreeSet

/** A workout out of a file. */
data class FoundWorkout(
    val startedAt: Instant,
    val on: LocalDate,
    val title: Label,
    val time: Seconds?,
    val measured: Measured,
)

/** What a file of health data holds. */
data class HealthFile(
    val source: Source,
    val workouts: List<FoundWorkout>,
    val figures: List<Figure>,
)

/**
 * A watch, the phone and an app may each write the same workout into their own file, some seconds apart.
 * Nobody begins two workouts within this time.
 */
val SAME_START: Duration = Duration.ofMinutes(2)

/** Without those that began at the same time as one in [known], or as one before them in the list. */
fun List<FoundWorkout>.unlike(known: List<Instant>): List<FoundWorkout> {
    val starts = known.toCollection(TreeSet())
    return sortedBy { it.startedAt }.filter { found ->
        val at = found.startedAt
        val isNew = listOfNotNull(starts.floor(at), starts.ceiling(at)).none { it in at - SAME_START..at + SAME_START }
        if (isNew) starts += found.startedAt
        isNew
    }
}
