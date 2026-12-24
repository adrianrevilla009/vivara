package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.training.application.KeepExercises
import io.github.adrianrevilla009.vivara.training.application.KeepWorkouts
import io.github.adrianrevilla009.vivara.training.application.ReadWorkouts
import io.github.adrianrevilla009.vivara.training.application.SessionPlace
import io.github.adrianrevilla009.vivara.training.domain.AssignmentId
import io.github.adrianrevilla009.vivara.training.domain.Exercise
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.ExerciseName
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.util.UUID

/** Implements the exercises of `contracts/openapi/training/v1.yaml`. */
@RestController
class ExerciseController(
    private val keep: KeepExercises,
    private val read: ReadWorkouts,
) {
    @GetMapping("/v1/exercises")
    fun all(context: RequestContext) = ItemsBody(keep.all(context).map { it.toBody() })

    @PostMapping("/v1/exercises")
    @ResponseStatus(HttpStatus.CREATED)
    fun add(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: ExerciseRequest,
    ): ReferenceBody {
        val muscles = request.muscles.orWrong("/muscles")
        if (muscles.size !in 1..MOST_MUSCLES) throw violation("/muscles", "are none or too many")
        val exercise =
            Exercise(
                NEW,
                ExerciseName.Own(request.name.toLabel("/name")),
                request.measure.constant("/measure"),
                muscles.mapIndexedTo(linkedSetOf()) { index, one -> one.constant("/muscles/$index") },
                request.equipment.constant("/equipment"),
            )
        return ReferenceBody(keep.add(context, keyOf(key)) { exercise.copy(id = it) }.orRefuse().value)
    }

    @DeleteMapping("/v1/exercises/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun retire(
        context: RequestContext,
        @PathVariable id: String,
    ) = keep.retire(context, parsed("id") { ExerciseId.parse(id) }).orRefuse()

    @GetMapping("/v1/exercises/{id}/progress")
    fun progress(
        context: RequestContext,
        @PathVariable id: String,
    ): ProgressBody {
        val (measure, points) = read.progress(context, parsed("id") { ExerciseId.parse(id) }).orRefuse()
        return ProgressBody(measure.name, points.map { PointBody(it.on, it.value) })
    }

    private companion object {
        const val MOST_MUSCLES = 5

        /** Until the use case gives it one. */
        val NEW = ExerciseId(UUID(0, 0))
    }
}

/** Implements the workouts of `contracts/openapi/training/v1.yaml`. */
@RestController
class WorkoutController(
    private val keep: KeepWorkouts,
    private val read: ReadWorkouts,
) {
    @GetMapping("/v1/workouts")
    fun between(
        context: RequestContext,
        @RequestParam from: LocalDate,
        @RequestParam to: LocalDate,
    ): ItemsBody<WorkoutBody> {
        checkDays(from, to)
        return ItemsBody(read.between(context, from, to).map { it.toBody() })
    }

    @PostMapping("/v1/workouts")
    @ResponseStatus(HttpStatus.CREATED)
    fun log(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: WorkoutRequest,
    ): LoggedBody {
        val session =
            request.assignmentId?.let { SessionPlace(AssignmentId(it), request.session.orWrong("/session")) }
        val logged = keep.log(context, keyOf(key), request.toDraft(), session).orRefuse()
        return LoggedBody(logged.id.value, logged.records.map { it.toBody() })
    }

    @GetMapping("/v1/workouts/{id}")
    fun find(
        context: RequestContext,
        @PathVariable id: String,
    ): WorkoutBody = read.find(context, idOf(id)).orRefuse().toBody()

    @PutMapping("/v1/workouts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun change(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: WorkoutRequest,
    ) = keep.change(context, idOf(id), request.toDraft()).orRefuse()

    @DeleteMapping("/v1/workouts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable id: String,
    ) = keep.remove(context, idOf(id)).orRefuse()

    @GetMapping("/v1/records")
    fun records(context: RequestContext) = ItemsBody(read.records(context).map { it.toBody() })

    @GetMapping("/v1/streak")
    fun streak(
        context: RequestContext,
        @RequestParam today: LocalDate,
    ) = read.streak(context, today).let { StreakBody(it.weeks, it.thisWeek) }

    private fun idOf(id: String) = parsed("id") { WorkoutId.parse(id) }
}
