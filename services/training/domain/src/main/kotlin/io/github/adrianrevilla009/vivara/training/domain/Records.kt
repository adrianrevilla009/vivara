package io.github.adrianrevilla009.vivara.training.domain

import java.time.LocalDate
import kotlin.math.roundToLong

/** In what somebody can be best: the heaviest five repetitions, or the fastest 5000 metres. */
data class Mark(
    val exercise: ExerciseId,
    val measure: Measure,
    /** Repetitions for [Measure.WEIGHT], metres for [Measure.DISTANCE], else 0. */
    val size: Int,
)

/** Grams for [Measure.WEIGHT], repetitions for [Measure.REPS], seconds else. */
data class Record(
    val mark: Mark,
    val value: Long,
    val on: LocalDate,
    val workout: WorkoutId,
)

/**
 * Of a day. For [Measure.WEIGHT] what one could lift once, in grams; for [Measure.DISTANCE] seconds for a kilometre.
 */
data class Point(
    val on: LocalDate,
    val value: Long,
)

/** With 8 repetitions of 60 kg one also has done 5 of them. */
@Suppress("MagicNumber") // the numbers people compare
private val REPETITIONS = listOf(1, 3, 5, 10)

private const val METRES_IN_KM = 1000

/** Of Epley's formula: each repetition is worth a thirtieth of the load. It says little beyond this many. */
private const val EPLEY = 30.0
private const val MOST_TO_ESTIMATE = 12

/** What a set is worth in each thing it counts for. */
fun Exercise.marksOf(set: WorkSet): Map<Mark, Long> {
    val reps = set.reps?.value
    val load = set.load?.value
    val time = set.time?.value
    return when (measure) {
        Measure.WEIGHT -> {
            if (reps == null || load == null || load == 0) {
                emptyMap()
            } else {
                REPETITIONS.filter { it <= reps }.associate { Mark(id, measure, it) to load.toLong() }
            }
        }

        Measure.REPS -> {
            reps?.let { mapOf(Mark(id, measure, 0) to it.toLong()) }.orEmpty()
        }

        Measure.TIME -> {
            time?.let { mapOf(Mark(id, measure, 0) to it.toLong()) }.orEmpty()
        }

        Measure.DISTANCE -> {
            val metres = set.distance?.value
            if (metres == null || time == null) {
                emptyMap()
            } else {
                mapOf(Mark(id, measure, metres) to time.toLong())
            }
        }
    }
}

private fun Measure.isBetter(
    value: Long,
    than: Long,
) = if (this == Measure.DISTANCE) value < than else value > than

/** The best of each mark. Of two that are as good the earlier one counts. */
fun recordsOf(
    workouts: List<Workout>,
    exercises: Map<ExerciseId, Exercise>,
): List<Record> {
    val best = linkedMapOf<Mark, Record>()
    val all = workouts.sortedBy { it.on }.flatMap { workout -> workout.sets.map { workout to it } }
    for ((workout, set) in all) {
        exercises[set.exercise]?.marksOf(set).orEmpty().forEach { (mark, value) ->
            val known = best[mark]
            if (known == null || mark.measure.isBetter(value, known.value)) {
                best[mark] = Record(mark, value, workout.on, workout.id)
            }
        }
    }
    return best.values.toList()
}

/** The best of each day, the oldest first. */
fun Exercise.progressIn(workouts: List<Workout>): List<Point> =
    workouts
        .sortedBy { it.on }
        .groupBy { it.on }
        .mapNotNull { (on, those) ->
            val values = those.flatMap { it.sets }.filter { it.exercise == id }.mapNotNull(::worth)
            val best = if (measure == Measure.DISTANCE) values.minOrNull() else values.maxOrNull()
            best?.let { Point(on, it) }
        }

private fun Exercise.worth(set: WorkSet): Long? {
    val reps = set.reps?.value
    val time = set.time?.value
    return when (measure) {
        Measure.WEIGHT -> {
            val load = set.load?.value
            if (reps == null || load == null || reps > MOST_TO_ESTIMATE) null else oneRepetition(load, reps)
        }

        Measure.REPS -> {
            reps?.toLong()
        }

        Measure.TIME -> {
            time?.toLong()
        }

        Measure.DISTANCE -> {
            val metres = set.distance?.value
            if (metres == null || time == null) null else time.toLong() * METRES_IN_KM / metres
        }
    }
}

private fun oneRepetition(
    load: Int,
    reps: Int,
): Long = if (reps == 1) load.toLong() else (load * (1 + reps / EPLEY)).roundToLong()
