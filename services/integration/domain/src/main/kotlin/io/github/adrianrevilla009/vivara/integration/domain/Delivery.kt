package io.github.adrianrevilla009.vivara.integration.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Duration
import java.time.Instant
import java.util.UUID

@JvmInline
value class DeliveryId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()
}

/** Something that happened in a tenant, ready to be told. */
data class News(
    /** The id of the event, which receivers use to tell repeats apart. */
    val event: UUID,
    val topic: Topic,
    /** JSON, exactly as it is signed and sent. */
    val body: String,
    /** The people it names, so that it goes when they do. */
    val people: Set<ActorId>,
)

enum class DeliveryState { PENDING, ARRIVED, FAILED }

/** One piece of news on its way to one webhook. */
data class Delivery(
    val id: DeliveryId,
    val webhook: WebhookId,
    val news: News,
    val createdAt: Instant,
    val nextAt: Instant,
    val state: DeliveryState = DeliveryState.PENDING,
    val attempts: Int = 0,
    /** What the last attempt ended with, for the administrator. */
    val outcome: String? = null,
) {
    fun arrived(outcome: String) = copy(state = DeliveryState.ARRIVED, outcome = outcome)

    /** After an attempt that failed at [now]; it has been counted already. */
    fun failed(
        outcome: String,
        now: Instant,
    ): Delivery {
        val pause = PAUSES.getOrNull(attempts - 1) ?: return copy(state = DeliveryState.FAILED, outcome = outcome)
        return copy(nextAt = now + pause, outcome = outcome)
    }

    fun again(now: Instant) = copy(state = DeliveryState.PENDING, attempts = 0, nextAt = now)

    companion object {
        /** Seven attempts in a bit more than a day. */
        val PAUSES: List<Duration> =
            listOf(1L, 5, 30, 2 * 60, 6 * 60, 16 * 60).map(Duration::ofMinutes)
    }
}
