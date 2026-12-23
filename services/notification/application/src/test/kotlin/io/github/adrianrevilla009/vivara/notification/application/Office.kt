package io.github.adrianrevilla009.vivara.notification.application

import io.github.adrianrevilla009.vivara.notification.domain.BookingChange
import io.github.adrianrevilla009.vivara.notification.domain.BookingId
import io.github.adrianrevilla009.vivara.notification.domain.BookingNews
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.ClassFacts
import io.github.adrianrevilla009.vivara.notification.domain.Contact
import io.github.adrianrevilla009.vivara.notification.domain.EmailAddress
import io.github.adrianrevilla009.vivara.notification.domain.Kind
import io.github.adrianrevilla009.vivara.notification.domain.Language
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.MessageState
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.notification.domain.Subscription
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Base64
import java.util.UUID

/** The stores in memory, with the use cases on top. A Monday at noon in Madrid. */
class Office {
    val time = SteppableTimeSource(Instant.parse("2026-06-01T10:00:00Z"))
    val ana = Reader(TenantId.new(), ActorId.new())
    val messages = linkedMapOf<MessageId, Message>()
    val nextAt = mutableMapOf<MessageId, Instant>()
    val reasons = mutableMapOf<MessageId, String>()
    val tally = mutableListOf<String>()
    val trail = mutableListOf<String>()

    /** What the mail server and the push services answer. */
    var answer: Delivery = Delivery.Done
    val answers = mutableMapOf<Subscription, Delivery>()
    val sent = mutableListOf<String>()
    private val people = mutableMapOf<Reader, Contact>()
    private val browsers = mutableListOf<Pair<Reader, Subscription>>()
    private val revisions = mutableMapOf<BookingId, Long>()
    private var inWork = false

    private val work =
        object : Work {
            override fun <T : Any> run(
                tenant: TenantId,
                work: () -> T,
            ): T {
                check(!inWork) { "No transaction in a transaction" }
                inWork = true
                return try {
                    work()
                } finally {
                    inWork = false
                }
            }
        }
    private val store = MemoryMessages()
    private val desk = Desk(MemoryContacts(), MemorySubscriptions(), store)
    private val queue = MemoryQueue()
    val keep = KeepContacts(work, desk.contacts, MemoryMembers(), desk.subscriptions, store, time)
    val plan = PlanMessages(work, desk.contacts, store, time)
    val send =
        SendMessages(
            work,
            queue,
            desk,
            mail = { contact, text -> deliver("${contact.email?.value}: ${text.subject}", answer) },
            push = {
                browser,
                _,
                text,
                ->
                deliver("${browser.endpoint.path}: ${text.subject}", answers[browser] ?: answer)
            },
            tally = { channel, outcome -> tally += "$channel $outcome" },
            time,
        )
    val operate =
        OperateMessages(work, queue, store, Recorder(), time)

    private fun deliver(
        what: String,
        answer: Delivery,
    ): Delivery {
        check(!inWork) { "Nothing is sent inside a transaction" }
        if (answer == Delivery.Done) sent += what
        return answer
    }

    fun introduce(email: String? = "ana@example.com") =
        keep.introduce(ana, email?.let(::EmailAddress), Language.ENGLISH, MADRID)

    fun news(
        change: BookingChange,
        revision: Long = 1,
        startsIn: Duration = Duration.ofDays(3),
        booking: BookingId = BOOKING,
    ) = BookingNews(booking, revision, ana, change, ClassFacts("Yoga", "Centro", MADRID, time.now() + startsIn))

    fun states(channel: Channel = Channel.EMAIL): List<Pair<Kind, MessageState>> =
        messages.values.filter { it.channel == channel }.map { it.kind to it.state }

    fun browser(name: String): Subscription {
        val text = Base64.getUrlEncoder()
        val key = text.encodeToString(ByteArray(65).also { it[0] = 4 })
        val secret = text.encodeToString(ByteArray(16))
        return checkNotNull(Subscription.of("https://push.example.com/$name", key, secret, setOf("push.example.com")))
    }

    private inner class Recorder : Trail {
        override fun retried(
            tenant: TenantId,
            operator: Actor.Operator,
            message: MessageId,
        ) {
            check(inWork)
            trail += "retried"
        }

        override fun listed(operator: Actor.Operator) {
            check(inWork)
            trail += "listed"
        }
    }

    private inner class MemoryContacts : Contacts {
        override fun find(reader: Reader) = people[reader].also { check(inWork) }

        override fun findToChange(reader: Reader) = find(reader)

        override fun save(
            reader: Reader,
            contact: Contact,
        ) {
            people[reader] = contact
        }

        override fun forget(reader: Reader) {
            people.remove(reader)
            browsers.removeIf { it.first == reader }
        }
    }

    private inner class MemoryMembers : Members {
        private val news = mutableMapOf<Reader, Pair<Boolean, Instant>>()

        override fun note(
            reader: Reader,
            here: Boolean,
            at: Instant,
        ): Boolean {
            check(inWork)
            val fresh = news[reader]?.let { at >= it.second } ?: true
            if (fresh) news[reader] = here to at
            return fresh
        }

        override fun hasLeft(reader: Reader) = news[reader]?.first == false
    }

    private inner class MemorySubscriptions : Subscriptions {
        override fun of(reader: Reader) = browsers.filter { it.first == reader }.map { it.second }

        override fun save(
            reader: Reader,
            subscription: Subscription,
        ) {
            remove(reader, subscription.id)
            browsers += reader to subscription
        }

        override fun remove(
            reader: Reader,
            id: UUID,
        ) {
            check(inWork)
            browsers.removeIf { it.first == reader && it.second.id == id }
        }
    }

    private inner class MemoryMessages :
        Messages,
        Attempts {
        override fun isNews(
            booking: BookingId,
            revision: Long,
            until: Instant,
        ): Boolean {
            val fresh = revision > (revisions[booking] ?: 0)
            if (fresh) revisions[booking] = revision
            return fresh
        }

        override fun add(message: Message) {
            messages[message.id] = message
            nextAt[message.id] = message.dueAt
        }

        override fun cancel(booking: BookingId) = cancelWhere { it.booking == booking }

        override fun cancelAll(reader: Reader) = cancelWhere { it.reader == reader }

        private fun cancelWhere(fits: (Message) -> Boolean) =
            messages.values
                .filter { fits(it) && it.state in setOf(MessageState.PENDING, MessageState.FAILED) }
                .forEach { messages[it.id] = it.copy(state = MessageState.CANCELLED) }

        private fun move(
            id: MessageId,
            state: MessageState,
        ) {
            check(inWork)
            val message = messages.getValue(id)
            if (message.state == MessageState.PENDING) messages[id] = message.copy(state = state)
        }

        override fun moveReminders(
            reader: Reader,
            before: Duration,
            now: Instant,
        ) = messages.values
            .filter { it.reader == reader && it.kind == Kind.REMINDER && it.dueAt > now }
            .forEach { nextAt[it.id] = it.about.startsAt - before }

        override fun claim(
            id: MessageId,
            now: Instant,
            until: Instant,
        ): Message? {
            val message = messages.getValue(id)
            if (message.state != MessageState.PENDING || nextAt.getValue(id) > now) return null
            nextAt[id] = until
            return message.copy(attempts = message.attempts + 1).also { messages[id] = it }
        }

        override fun postpone(
            id: MessageId,
            until: Instant,
        ) {
            nextAt[id] = until
            messages.computeIfPresent(id) { _, old -> old.copy(attempts = old.attempts - 1) }
        }

        override fun failed(
            id: MessageId,
            reason: String,
            next: Instant?,
        ) {
            reasons[id] = reason
            if (next == null) move(id, MessageState.FAILED) else nextAt[id] = next
        }

        override fun sent(
            id: MessageId,
            now: Instant,
        ) = move(id, MessageState.SENT)

        override fun skip(id: MessageId) = move(id, MessageState.SKIPPED)

        override fun retry(
            id: MessageId,
            now: Instant,
        ): Boolean {
            val failed = messages[id]?.state == MessageState.FAILED
            if (failed) {
                messages[id] = messages.getValue(id).copy(state = MessageState.PENDING, attempts = 0)
                nextAt[id] = now
            }
            return failed
        }

        override fun deleteOld(end: Instant) {
            messages.values.removeIf { it.about.startsAt < end }
        }
    }

    private inner class MemoryQueue : Queue {
        override fun due(
            channel: Channel,
            now: Instant,
            limit: Int,
        ) = messages.values
            .filter { it.channel == channel && it.state == MessageState.PENDING && nextAt.getValue(it.id) <= now }
            .take(limit)
            .map { it.reader.tenant to it.id }

        override fun failed(
            operator: Actor.Operator,
            before: MessageId?,
            limit: Int,
        ) = messages.values
            .filter { it.state == MessageState.FAILED }
            .map { Failure(it, reasons.getValue(it.id)) }

        override fun tenantOf(
            operator: Actor.Operator,
            id: MessageId,
        ) = messages[id]?.reader?.tenant

        override fun withOld(end: Instant) =
            messages.values
                .filter { it.about.startsAt < end }
                .map { it.reader.tenant }
                .distinct()
    }

    companion object {
        val MADRID: ZoneId = ZoneId.of("Europe/Madrid")
        val BOOKING = BookingId(UuidV7.generate())
    }
}
