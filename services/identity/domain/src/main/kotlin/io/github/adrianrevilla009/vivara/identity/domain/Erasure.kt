package io.github.adrianrevilla009.vivara.identity.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Duration
import java.time.Instant
import java.util.UUID

@JvmInline
value class ErasureId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()
}

/**
 * A person deletes their account. Every service is asked twice: what another service wrote about
 * the person during the first round, or a token that was still valid, is gone after the second.
 */
data class Erasure(
    val id: ErasureId,
    val person: ActorId,
    val requestedAt: Instant,
    val round: Int,
    val askedAt: Instant,
    /** The services that are done with this [round]. */
    val answered: Set<String> = emptySet(),
    val finishedAt: Instant? = null,
) {
    fun answered(
        service: String,
        round: Int,
    ) = if (round == this.round) copy(answered = answered + service) else this

    /** What to do now when the [services] have to be done with it: null is nothing. */
    fun next(
        services: Set<String>,
        now: Instant,
    ): Erasure? {
        val isDone = answered.containsAll(services)
        return when {
            finishedAt != null || now < askedAt + PAUSE -> null
            isDone && round == ROUNDS -> copy(finishedAt = now)
            isDone -> copy(round = round + 1, askedAt = now, answered = emptySet())
            else -> copy(askedAt = now) // the question or the answer was lost, or a service is down
        }
    }

    /** Whether somebody has to look why it does not end. The law gives a month. */
    fun isLate(now: Instant) = finishedAt == null && requestedAt + LATE < now

    companion object {
        const val ROUNDS = 2

        /** Longer than any token lives and any event travels. */
        val PAUSE: Duration = Duration.ofHours(1)
        val LATE: Duration = Duration.ofDays(3)

        fun begin(
            id: ErasureId,
            person: ActorId,
            now: Instant,
        ) = Erasure(id, person, now, round = 1, askedAt = now)
    }
}
