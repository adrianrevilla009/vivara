package io.github.adrianrevilla009.vivara.training.domain

import java.time.LocalDate

/** So many sets of an exercise. */
data class Work(
    val exercise: ExerciseId,
    val sets: Int,
    val reps: Reps? = null,
    val load: Grams? = null,
    val time: Seconds? = null,
    val distance: Metres? = null,
    val effort: Effort? = null,
) {
    init {
        require(sets in 1..MOST_SETS) { "$sets sets" }
    }

    companion object {
        const val MOST_SETS = 50
    }
}

/** What is planned for a day, counted from the first day of the program. */
data class Session(
    val week: Int,
    val day: Int,
    val title: Label,
    val note: Note,
    val work: List<Work>,
) {
    init {
        require(week in 1..MOST_WEEKS) { "Week $week" }
        require(day in 1..DAYS) { "Day $day" }
        require(work.size <= MOST_WORK) { "${work.size} exercises" }
    }

    fun on(start: LocalDate): LocalDate = start.plusWeeks(week - 1L).plusDays(day - 1L)

    companion object {
        const val MOST_WEEKS = 52
        const val DAYS = 7
        const val MOST_WORK = 30
    }
}

/** A plan over several weeks. Its sessions are in the order of their days. */
data class Program(
    val id: ProgramId,
    val title: Label,
    val sessions: List<Session>,
) {
    init {
        require(sessions.size in 1..MOST_SESSIONS) { "${sessions.size} sessions" }
        require(sessions == inOrder(sessions)) { "Sessions out of order" }
    }

    companion object {
        const val MOST_SESSIONS = 200

        fun inOrder(sessions: List<Session>) = sessions.sortedWith(compareBy({ it.week }, { it.day }))
    }
}

/** A program as it was when a person got it. Later changes of the program do not touch it. */
data class Assignment(
    val id: AssignmentId,
    val title: Label,
    val person: Person,
    val startsOn: LocalDate,
    val sessions: List<Session>,
    /** Places of the sessions that were done. */
    val done: Set<Int> = emptySet(),
)
