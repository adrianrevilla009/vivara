package io.github.adrianrevilla009.vivara.training.domain

/** What counts in an exercise. */
enum class Measure {
    /** The heaviest load for a number of repetitions. */
    WEIGHT,

    /** The most repetitions at once. */
    REPS,

    /** The longest time. */
    TIME,

    /** The shortest time over a distance. */
    DISTANCE,
}

enum class Muscle { CHEST, BACK, SHOULDERS, ARMS, CORE, GLUTES, LEGS, FULL_BODY, HEART }

enum class Equipment {
    NONE,
    BARBELL,
    DUMBBELL,
    KETTLEBELL,
    MACHINE,
    CABLE,
    BAND,
    ROPE,
    BOX,
    BALL,
    SLED,
    ROWER,
    SKI_ERG,
    BIKE,
    TREADMILL,
    BAR,
}

/** What an exercise is called: everybody's have a name in each language, those of a tenant one name. */
sealed interface ExerciseName {
    data class Own(
        val name: Label,
    ) : ExerciseName

    data class Everybodys(
        val english: Label,
        val spanish: Label,
    ) : ExerciseName
}

data class Exercise(
    val id: ExerciseId,
    val name: ExerciseName,
    val measure: Measure,
    val muscles: Set<Muscle>,
    val equipment: Equipment,
    /** No longer offered; old workouts still name it. */
    val retired: Boolean = false,
) {
    val isOwn get() = name is ExerciseName.Own

    /** Whether [set] says what counts in this exercise. */
    fun fits(set: WorkSet): Boolean =
        when (measure) {
            Measure.WEIGHT -> set.reps != null && set.load != null
            Measure.REPS -> set.reps != null
            Measure.TIME -> set.time != null
            Measure.DISTANCE -> set.distance != null
        }
}
