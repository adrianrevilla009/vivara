package io.github.adrianrevilla009.vivara.notification.application

import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.Contact
import io.github.adrianrevilla009.vivara.notification.domain.Departure
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.Subscription
import io.github.adrianrevilla009.vivara.notification.domain.Wording
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration

/** The stores a message needs on its way out. */
class Desk(
    val contacts: Contacts,
    val subscriptions: Subscriptions,
    val attempts: Attempts,
)

/**
 * Sends what is due. Several instances may do it at once. Nothing is sent inside a
 * transaction: a message is claimed, sent, and then noted. A crash in between sends
 * it again when the claim ends, so a message arrives at least once.
 */
@Suppress("LongParameterList") // the ports of the use case
class SendMessages(
    private val work: Work,
    private val queue: Queue,
    private val desk: Desk,
    private val mail: Mail,
    private val push: Push,
    private val tally: Tally,
    private val time: TimeSource,
) {
    /** Returns how many messages were due; ask again while it is a full [BATCH]. */
    fun sendDue(channel: Channel): Int {
        val due = queue.due(channel, time.now(), BATCH)
        due.forEach { (tenant, id) -> send(tenant, id) }
        return due.size
    }

    private fun send(
        tenant: TenantId,
        id: MessageId,
    ) {
        val leaving = work.run(tenant) { listOfNotNull(prepare(id)) }.singleOrNull() ?: return
        val delivery =
            when (leaving.message.channel) {
                Channel.EMAIL -> byMail(leaving)
                Channel.PUSH -> byPush(leaving)
            }
        work.run(tenant) { note(leaving.message, delivery) }
    }

    private class Leaving(
        val message: Message,
        val contact: Contact,
        val browsers: List<Subscription>,
    )

    private fun prepare(id: MessageId): Leaving? {
        val now = time.now()
        val message = desk.attempts.claim(id, now, now + CLAIM) ?: return null
        return when (val departure = message.departure(desk.contacts.find(message.reader), now)) {
            is Departure.Skip -> null.also { skip(message) }
            is Departure.Wait -> null.also { desk.attempts.postpone(id, departure.until) }
            is Departure.Go -> Leaving(message, departure.contact, desk.subscriptions.of(message.reader))
        }
    }

    private fun byMail(leaving: Leaving): Delivery =
        if (leaving.contact.email == null) {
            Delivery.Gone
        } else {
            mail.send(leaving.contact, leaving.text())
        }

    /**
     * To every browser of the person; one that is gone is forgotten. Once one has the message it
     * counts as sent: trying again would repeat it there.
     */
    private fun byPush(leaving: Leaving): Delivery {
        val results = leaving.browsers.associateWith { push.send(it, leaving.message, leaving.text()) }
        val gone = results.filterValues { it is Delivery.Gone }.keys
        if (gone.isNotEmpty()) {
            val reader = leaving.message.reader
            work.run(reader.tenant) { gone.forEach { desk.subscriptions.remove(reader, it.id) } }
        }
        return results.values.firstOrNull { it is Delivery.Done }
            ?: results.values.firstOrNull { it is Delivery.Failed }
            ?: Delivery.Gone
    }

    private fun Leaving.text() = Wording.of(message.kind, message.about, contact.language)

    private fun note(
        message: Message,
        delivery: Delivery,
    ) = when (delivery) {
        is Delivery.Done -> {
            desk.attempts.sent(message.id, time.now())
            tally.count(message.channel, "sent")
        }

        is Delivery.Gone -> {
            skip(message)
        }

        is Delivery.Failed -> {
            val next = message.retryAt(time.now())
            desk.attempts.failed(message.id, delivery.reason, next)
            tally.count(message.channel, if (next == null) "failed" else "retried")
        }
    }

    private fun skip(message: Message) {
        desk.attempts.skip(message.id)
        tally.count(message.channel, "skipped")
    }

    /** Old messages say where somebody was; nobody needs them for long. Failed ones stay as long. */
    fun forgetOld() {
        val end = time.now() - KEEP
        queue.withOld(end).forEach { tenant -> work.run(tenant) { desk.attempts.deleteOld(end) } }
    }

    companion object {
        const val BATCH = 50

        /** Longer than any attempt takes. */
        val CLAIM: Duration = Duration.ofMinutes(5)
        val KEEP: Duration = Duration.ofDays(30)
    }
}
