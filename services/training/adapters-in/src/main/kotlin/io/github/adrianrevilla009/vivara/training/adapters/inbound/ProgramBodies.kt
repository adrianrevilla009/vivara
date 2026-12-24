package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.training.domain.Assignment
import io.github.adrianrevilla009.vivara.training.domain.Effort
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.Grams
import io.github.adrianrevilla009.vivara.training.domain.Metres
import io.github.adrianrevilla009.vivara.training.domain.Program
import io.github.adrianrevilla009.vivara.training.domain.Reps
import io.github.adrianrevilla009.vivara.training.domain.Seconds
import io.github.adrianrevilla009.vivara.training.domain.Session
import io.github.adrianrevilla009.vivara.training.domain.Work
import java.time.LocalDate
import java.util.UUID

data class WorkBody(
    val exerciseId: UUID?,
    val sets: Int?,
    val reps: Int?,
    val grams: Int?,
    val seconds: Int?,
    val metres: Int?,
    val rpe: Int?,
)

data class SessionBody(
    val week: Int?,
    val day: Int?,
    val title: String?,
    val note: String?,
    val work: List<WorkBody>?,
)

data class ProgramRequest(
    val title: String?,
    val sessions: List<SessionBody>?,
)

data class ProgramBody(
    val id: UUID,
    val title: String,
    val sessions: List<SessionBody>,
)

data class ProgramLineBody(
    val id: UUID,
    val title: String,
    val sessions: Int,
)

data class AssignmentRequest(
    val personId: UUID?,
    val name: String?,
    val startsOn: LocalDate?,
)

data class PersonBody(
    val personId: UUID,
    val name: String,
)

data class AssignmentBody(
    val id: UUID,
    val title: String,
    val person: PersonBody,
    val startsOn: LocalDate,
    val sessions: Int,
    val done: Int,
)

data class PlannedSessionBody(
    val week: Int,
    val day: Int,
    val title: String,
    val note: String,
    val work: List<WorkBody>,
    val on: LocalDate,
    val done: Boolean,
)

data class MyProgramBody(
    val id: UUID,
    val title: String,
    val startsOn: LocalDate,
    val sessions: List<PlannedSessionBody>,
)

internal fun ProgramRequest.toSessions(): List<Session> {
    val planned = sessions.orWrong("/sessions")
    if (planned.size !in 1..Program.MOST_SESSIONS) throw violation("/sessions", "are none or too many")
    return planned.mapIndexed { index, session -> session.toSession("/sessions/$index") }
}

private fun SessionBody.toSession(at: String) =
    within(at) {
        Session(
            week.orWrong("$at/week"),
            day.orWrong("$at/day"),
            title.toLabel("$at/title"),
            note.toNote("$at/note"),
            work.orWrong("$at/work").mapIndexed { index, one -> one.toWork("$at/work/$index") },
        )
    }

private fun WorkBody.toWork(at: String) =
    within(at) {
        Work(
            ExerciseId(exerciseId.orWrong("$at/exerciseId")),
            sets.orWrong("$at/sets"),
            reps?.let(::Reps),
            grams?.let(::Grams),
            seconds?.let(::Seconds),
            metres?.let(::Metres),
            rpe?.let(::Effort),
        )
    }

private fun Work.toBody() =
    WorkBody(
        exercise.value,
        sets,
        reps?.value,
        load?.value,
        time?.value,
        distance?.value,
        effort?.value,
    )

internal fun Program.toBody() =
    ProgramBody(
        id.value,
        title.value,
        sessions.map { SessionBody(it.week, it.day, it.title.value, it.note.value, it.work.map(Work::toBody)) },
    )

internal fun Assignment.toBody() =
    AssignmentBody(
        id.value,
        title.value,
        PersonBody(person.id.value, person.name.value),
        startsOn,
        sessions.size,
        done.size,
    )

internal fun Assignment.toMine() =
    MyProgramBody(
        id.value,
        title.value,
        startsOn,
        sessions.mapIndexed { place, session ->
            PlannedSessionBody(
                session.week,
                session.day,
                session.title.value,
                session.note.value,
                session.work.map(Work::toBody),
                session.on(startsOn),
                place in done,
            )
        },
    )
