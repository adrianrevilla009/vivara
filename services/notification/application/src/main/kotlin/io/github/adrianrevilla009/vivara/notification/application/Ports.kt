package io.github.adrianrevilla009.vivara.notification.application

import io.github.adrianrevilla009.vivara.notification.domain.BookingId
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.Contact
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.notification.domain.Subscription
import io.github.adrianrevilla009.vivara.notification.domain.Text
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Runs work in one transaction that sees one tenant. */
interface Work {
    fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T
}

/** Finds messages of all tenants; every change happens in the [Work] of one. */
interface Queue {
    /** Messages of [channel] to send at [now], those waiting longest first. */
    fun due(
        channel: Channel,
        now: Instant,
        limit: Int,
    ): List<Pair<TenantId, MessageId>>

    /** Failed messages, newest first, older than [before]. */
    fun failed(
        operator: Actor.Operator,
        before: MessageId?,
        limit: Int,
    ): List<Failure>

    fun tenantOf(
        operator: Actor.Operator,
        id: MessageId,
    ): TenantId?

    /** Tenants with messages that ended before [end]. */
    fun withOld(end: Instant): List<TenantId>
}

data class Failure(
    val message: Message,
    val reason: String,
)

interface Contacts {
    fun find(reader: Reader): Contact?

    /** The same, and nobody else changes it until the transaction ends. */
    fun findToChange(reader: Reader): Contact?

    fun save(
        reader: Reader,
        contact: Contact,
    )

    /** With everything it says about the person. */
    fun forget(reader: Reader)
}

/**
 * What the tenant service said about who is here. A token outlives a membership by some
 * minutes, so its word is not enough.
 */
interface Members {
    /** Keeps the newest word about a person; false when a newer one is known already. */
    fun note(
        reader: Reader,
        here: Boolean,
        at: Instant,
    ): Boolean

    fun hasLeft(reader: Reader): Boolean
}

interface Subscriptions {
    fun of(reader: Reader): List<Subscription>

    /** The browser belongs to this reader now, and to nobody else in the tenant. */
    fun save(
        reader: Reader,
        subscription: Subscription,
    )

    fun remove(
        reader: Reader,
        id: UUID,
    )
}

/** What is planned to be sent. */
interface Messages {
    /** Notes the newest change of a booking; false when a newer one, or this one, is known already. */
    fun isNews(
        booking: BookingId,
        revision: Long,
        until: Instant,
    ): Boolean

    fun add(message: Message)

    /** Cancels what is not sent about [booking], failed messages too: nobody shall send them again. */
    fun cancel(booking: BookingId)

    fun cancelAll(reader: Reader)

    /** Reminders not sent yet come so long before their class from now on. */
    fun moveReminders(
        reader: Reader,
        before: Duration,
        now: Instant,
    )
}

/** A message on its way out. */
interface Attempts {
    /**
     * Takes a due message for one attempt; until [until] nobody else gets it. Null when it
     * is taken, done or not due.
     */
    fun claim(
        id: MessageId,
        now: Instant,
        until: Instant,
    ): Message?

    /** Gives a claimed message back without counting the attempt. */
    fun postpone(
        id: MessageId,
        until: Instant,
    )

    /** Notes a failed attempt; without [next] it was the last. */
    fun failed(
        id: MessageId,
        reason: String,
        next: Instant?,
    )

    fun sent(
        id: MessageId,
        now: Instant,
    )

    fun skip(id: MessageId)

    /** Sends a failed message again, from the first attempt; false when it is not failed. */
    fun retry(
        id: MessageId,
        now: Instant,
    ): Boolean

    fun deleteOld(end: Instant)
}

/** What came of an attempt. */
sealed interface Delivery {
    data object Done : Delivery

    /** Nobody is there any more, so trying again is pointless. */
    data object Gone : Delivery

    /** [reason] is for operators: no address, no text. */
    data class Failed(
        val reason: String,
    ) : Delivery
}

fun interface Mail {
    fun send(
        contact: Contact,
        text: Text,
    ): Delivery
}

fun interface Push {
    fun send(
        subscription: Subscription,
        message: Message,
        text: Text,
    ): Delivery
}

/** Counts what became of messages, for dashboards and alerts. */
fun interface Tally {
    fun count(
        channel: Channel,
        outcome: String,
    )
}

/** Records what operators do and look at. */
interface Trail {
    fun retried(
        tenant: TenantId,
        operator: Actor.Operator,
        message: MessageId,
    )

    /** For the platform: the list spans all tenants. */
    fun listed(operator: Actor.Operator)
}
