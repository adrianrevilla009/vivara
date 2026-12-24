package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.training.application.WorkoutDraft
import io.github.adrianrevilla009.vivara.training.domain.Effort
import io.github.adrianrevilla009.vivara.training.domain.Exercise
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.ExerciseName
import io.github.adrianrevilla009.vivara.training.domain.Grams
import io.github.adrianrevilla009.vivara.training.domain.Metres
import io.github.adrianrevilla009.vivara.training.domain.Record
import io.github.adrianrevilla009.vivara.training.domain.Reps
import io.github.adrianrevilla009.vivara.training.domain.Seconds
import io.github.adrianrevilla009.vivara.training.domain.WorkSet
import io.github.adrianrevilla009.vivara.training.domain.Workout
import java.time.LocalDate
import java.util.UUID

data class NamesBody(
    val en: String,
    val es: String,
)

data class ExerciseBody(
    val id: UUID,
    val name: String?,
    val names: NamesBody?,
    val measure: String,
    val muscles: List<String>,
    val equipment: String,
    val own: Boolean,
    val retired: Boolean,
)

data class ExerciseRequest(
    val name: String?,
    val measure: String?,
    val muscles: List<String>?,
    val equipment: String?,
)

data class SetBody(
    val exerciseId: UUID?,
    val reps: Int?,
    val grams: Int?,
    val seconds: Int?,
    val metres: Int?,
    val rpe: Int?,
)

data class WorkoutRequest(
    val on: LocalDate?,
    val title: String?,
    val sets: List<SetBody>?,
    val seconds: Int?,
    val note: String?,
    val assignmentId: UUID?,
    val session: Int?,
)

data class WorkoutBody(
    val id: UUID,
    val on: LocalDate,
    val title: String,
    val seconds: Int?,
    val note: String,
    val sets: List<SetBody>,
    val source: String,
    val metres: Int?,
    val kcal: Int?,
    val averageHeartRate: Int?,
)

data class RecordBody(
    val exerciseId: UUID,
    val kind: String,
    val size: Int,
    val value: Long,
    val on: LocalDate,
    val workoutId: UUID,
)

data class LoggedBody(
    val id: UUID,
    val records: List<RecordBody>,
)

data class PointBody(
    val on: LocalDate,
    val value: Long,
)

data class ProgressBody(
    val measure: String,
    val items: List<PointBody>,
)

data class StreakBody(
    val weeks: Int,
    val thisWeek: Int,
)

internal fun Exercise.toBody() =
    ExerciseBody(
        id = id.value,
        name = (name as? ExerciseName.Own)?.name?.value,
        names = (name as? ExerciseName.Everybodys)?.let { NamesBody(it.english.value, it.spanish.value) },
        measure = measure.name,
        muscles = muscles.map { it.name },
        equipment = equipment.name,
        own = isOwn,
        retired = retired,
    )

internal fun WorkoutRequest.toDraft(): WorkoutDraft {
    val done = sets.orWrong("/sets")
    if (done.size > Workout.MOST_SETS) throw violation("/sets", "are more than ${Workout.MOST_SETS}")
    return WorkoutDraft(
        on.orWrong("/on"),
        title.toLabel("/title"),
        done.mapIndexed { index, set -> set.toSet("/sets/$index") },
        seconds?.let { within("/seconds") { Seconds(it) } },
        note.toNote("/note"),
    )
}

private fun SetBody.toSet(at: String) =
    within(at) {
        WorkSet(
            ExerciseId(exerciseId.orWrong("$at/exerciseId")),
            reps?.let(::Reps),
            grams?.let(::Grams),
            seconds?.let(::Seconds),
            metres?.let(::Metres),
            rpe?.let(::Effort),
        )
    }

internal fun Workout.toBody() =
    WorkoutBody(
        id = id.value,
        on = on,
        title = title.value,
        seconds = time?.value,
        note = note.value,
        sets =
            sets.map {
                SetBody(
                    it.exercise.value,
                    it.reps?.value,
                    it.load?.value,
                    it.time?.value,
                    it.distance?.value,
                    it.effort?.value,
                )
            },
        source = source.name,
        metres = measured.distance?.value,
        kcal = measured.kcal,
        averageHeartRate = measured.averageHeartRate,
    )

internal fun Record.toBody() = RecordBody(mark.exercise.value, mark.measure.name, mark.size, value, on, workout.value)
