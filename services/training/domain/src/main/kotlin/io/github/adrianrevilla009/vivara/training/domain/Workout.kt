package io.github.adrianrevilla009.vivara.training.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.LocalDate

/** One set of an exercise; its [Measure] says what has to be there. */
data class WorkSet(
    val exercise: ExerciseId,
    val reps: Reps? = null,
    val load: Grams? = null,
    val time: Seconds? = null,
    val distance: Metres? = null,
    val effort: Effort? = null,
)

enum class Source { MANUAL, APPLE_HEALTH, FIT, GPX }

/** What a watch or a phone measured during a workout. */
data class Measured(
    val distance: Metres? = null,
    val kcal: Int? = null,
    val averageHeartRate: Int? = null,
) {
    init {
        require(kcal == null || kcal in 0..MOST_KCAL) { "$kcal kcal" }
        require(averageHeartRate == null || averageHeartRate in HEART_RATES) { "$averageHeartRate beats a minute" }
    }

    companion object {
        const val MOST_KCAL = 50_000
        val HEART_RATES = 20..260
    }
}

/** What somebody did on a day of their own calendar. */
data class Workout(
    val id: WorkoutId,
    val person: ActorId,
    val on: LocalDate,
    val title: Label,
    val sets: List<WorkSet>,
    val time: Seconds? = null,
    val note: Note = Note.EMPTY,
    val source: Source = Source.MANUAL,
    val measured: Measured = Measured(),
) {
    init {
        require(sets.size <= MOST_SETS) { "${sets.size} sets" }
    }

    companion object {
        const val MOST_SETS = 200
    }
}
