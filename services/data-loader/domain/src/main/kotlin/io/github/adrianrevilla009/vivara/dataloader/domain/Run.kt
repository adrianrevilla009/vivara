package io.github.adrianrevilla009.vivara.dataloader.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.time.Instant
import java.util.UUID

@JvmInline
value class RunId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): RunId = RunId(parseUuid(text))
    }
}

enum class RunState {
    RUNNING,
    COMPLETED,
    FAILED,

    /** The process that ran it went away. */
    INTERRUPTED,
}

/** How far a run got. */
data class Tally(
    val read: Long = 0,
    val rejected: Long = 0,
    /** New or changed foods handed to the catalog. */
    val sent: Long = 0,
) {
    operator fun plus(other: Tally) = Tally(read + other.read, rejected + other.rejected, sent + other.sent)
}

/** One load of one source. */
data class Run(
    val id: RunId,
    val source: Source,
    val state: RunState,
    val startedAt: Instant,
    val finishedAt: Instant? = null,
    val tally: Tally = Tally(),
    /** For operators: what went wrong. */
    val failure: String? = null,
)

/** A record that was left out, and why. */
data class Rejected(
    /** Counted from 1 in the order of the source. */
    val position: Long,
    val sourceId: String,
    val defect: Defect,
) {
    companion object {
        private const val MOST_CHARACTERS = 40

        /** The id may be what is wrong, so only its readable beginning is kept. */
        fun at(
            position: Long,
            sourceId: String,
            defect: Defect,
        ) = Rejected(position, sourceId.filterNot(Char::isISOControl).take(MOST_CHARACTERS), defect)
    }
}
