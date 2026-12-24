package io.github.adrianrevilla009.vivara.training.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.util.UUID

@JvmInline
value class ExerciseId(
    val value: UUID,
) {
    override fun toString() = "$value"

    companion object {
        fun parse(text: String) = ExerciseId(parseUuid(text))
    }
}

@JvmInline
value class WorkoutId(
    val value: UUID,
) {
    override fun toString() = "$value"

    companion object {
        fun parse(text: String) = WorkoutId(parseUuid(text))
    }
}

@JvmInline
value class ProgramId(
    val value: UUID,
) {
    override fun toString() = "$value"

    companion object {
        fun parse(text: String) = ProgramId(parseUuid(text))
    }
}

/** A program that was given to a person. */
@JvmInline
value class AssignmentId(
    val value: UUID,
) {
    override fun toString() = "$value"

    companion object {
        fun parse(text: String) = AssignmentId(parseUuid(text))
    }
}

@JvmInline
value class WodId(
    val value: UUID,
) {
    override fun toString() = "$value"

    companion object {
        fun parse(text: String) = WodId(parseUuid(text))
    }
}

@JvmInline
value class ResultId(
    val value: UUID,
) {
    override fun toString() = "$value"

    companion object {
        fun parse(text: String) = ResultId(parseUuid(text))
    }
}

/** A name or a title in one line. */
@JvmInline
value class Label private constructor(
    val value: String,
) {
    override fun toString() = value

    companion object {
        const val LONGEST = 80

        fun of(text: String): Label? =
            text
                .trim()
                .takeIf { it.isNotEmpty() && it.length <= LONGEST && it.none(Char::isISOControl) }
                ?.let(::Label)
    }
}

/** Free text, also several lines or none. What it says never shows in a log. */
@JvmInline
value class Note private constructor(
    val value: String,
) {
    override fun toString() = "Note(${value.length})"

    companion object {
        const val LONGEST = 2000
        val EMPTY = Note("")

        fun of(text: String): Note? =
            text
                .trim()
                .takeIf { it.length <= LONGEST && it.none { char -> char.isISOControl() && char !in "\n\r\t" } }
                ?.let(::Note)
    }
}

@JvmInline
value class Grams(
    val value: Int,
) {
    init {
        require(value in 0..MOST) { "A weight of $value g" }
    }

    companion object {
        const val MOST = 1_000_000
    }
}

@JvmInline
value class Metres(
    val value: Int,
) {
    init {
        require(value in 1..MOST) { "A distance of $value m" }
    }

    companion object {
        const val MOST = 1_000_000
    }
}

@JvmInline
value class Seconds(
    val value: Int,
) {
    init {
        require(value in 1..MOST) { "A time of $value s" }
    }

    companion object {
        /** Two days: some races take that long. */
        const val MOST = 172_800
    }
}

@JvmInline
value class Reps(
    val value: Int,
) {
    init {
        require(value in 1..MOST) { "$value repetitions" }
    }

    companion object {
        const val MOST = 10_000
    }
}

/** How hard it felt, from 1 to 10. */
@JvmInline
value class Effort(
    val value: Int,
) {
    init {
        require(value in 1..HARDEST) { "An effort of $value" }
    }

    companion object {
        const val HARDEST = 10
    }
}

data class Person(
    val id: ActorId,
    val name: Label,
)
