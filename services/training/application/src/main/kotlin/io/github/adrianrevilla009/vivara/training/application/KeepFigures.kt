package io.github.adrianrevilla009.vivara.training.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.training.domain.Figure
import io.github.adrianrevilla009.vivara.training.domain.FigureKind
import io.github.adrianrevilla009.vivara.training.domain.FoundWorkout
import io.github.adrianrevilla009.vivara.training.domain.HealthFile
import io.github.adrianrevilla009.vivara.training.domain.SAME_START
import io.github.adrianrevilla009.vivara.training.domain.Source
import io.github.adrianrevilla009.vivara.training.domain.Workout
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import io.github.adrianrevilla009.vivara.training.domain.unlike
import java.io.InputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

/** Body measures and daily figures of a person. */
class KeepFigures(
    private val work: Work,
    private val figures: Figures,
    private val consents: Consents,
    private val time: TimeSource,
) {
    fun between(
        context: RequestContext,
        kind: FigureKind,
        from: LocalDate,
        to: LocalDate,
    ): List<Figure> = work.run(context.tenantId, context.person) { figures.between(kind, from, to) }

    fun note(
        context: RequestContext,
        kind: FigureKind,
        on: LocalDate,
        value: BigDecimal,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            val rounded = kind.value(value)
            when {
                !consents.hold(context.person) -> {
                    refused(Refusal.NO_CONSENT)
                }

                rounded == null -> {
                    refused(Refusal.WRONG_FIGURE)
                }

                on > time.latestDay() -> {
                    refused(Refusal.IN_THE_FUTURE)
                }

                else -> {
                    val figure = Figure(on, kind, rounded, Source.MANUAL)
                    Outcome.success(figures.note(context.person, figure))
                }
            }
        }

    fun remove(
        context: RequestContext,
        kind: FigureKind,
        on: LocalDate,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            if (figures.remove(kind, on)) Outcome.success(Unit) else refused(Refusal.NOT_FOUND)
        }
}

/** What a file added. */
data class Imported(
    val source: Source,
    val workouts: Int,
    val figures: Int,
    /** What was there already. */
    val known: Int,
)

/** Takes in files of health data. The same file twice, or a newer one with the same days, adds nothing twice. */
@Suppress("LongParameterList") // the ports of the use case
class ImportHealth(
    private val work: Work,
    private val files: HealthFiles,
    private val workouts: FoundWorkouts,
    private val figures: Figures,
    private val consents: Consents,
    private val events: TrainingEvents,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun import(
        context: RequestContext,
        content: InputStream,
        zone: ZoneId,
    ): Outcome<Refusal, Imported> {
        // Asked before, so that nobody sends a large file for nothing, and again before anything is written.
        if (!agreed(context)) return refused(Refusal.NO_CONSENT)
        val file =
            try {
                files.read(content, zone)
            } catch (_: UnreadableFile) {
                null
            }
        return if (file == null) refused(Refusal.UNREADABLE_FILE) else keep(context, file)
    }

    private fun agreed(context: RequestContext) =
        work.run(context.tenantId, context.person) { consents.hold(context.person) }

    private fun keep(
        context: RequestContext,
        file: HealthFile,
    ): Outcome<Refusal, Imported> =
        work.run(context.tenantId, context.person) {
            if (consents.hold(context.person)) {
                workouts.lock(context.person)
                val found = file.workouts.filter { it.on <= time.latestDay() }
                val fresh = found.unlike(startsAround(found))
                fresh.forEach { add(context, file.source, it) }
                val days = file.figures.filter { it.on <= time.latestDay() }
                val changed = figures.merge(context.person, days)
                val known = found.size - fresh.size + days.size - changed
                Outcome.success(Imported(file.source, fresh.size, changed, known))
            } else {
                refused(Refusal.NO_CONSENT)
            }
        }

    private fun startsAround(found: List<FoundWorkout>) =
        if (found.isEmpty()) {
            emptyList()
        } else {
            workouts.starts(found.minOf { it.startedAt } - SAME_START, found.maxOf { it.startedAt } + SAME_START)
        }

    private fun add(
        context: RequestContext,
        source: Source,
        found: FoundWorkout,
    ) {
        val workout =
            Workout(
                WorkoutId(ids.next()),
                context.person,
                found.on,
                found.title,
                emptyList(),
                found.time,
                source = source,
                measured = found.measured,
            )
        workouts.add(workout, found)
        events.logged(context.tenantId, workout, time.now())
    }
}
