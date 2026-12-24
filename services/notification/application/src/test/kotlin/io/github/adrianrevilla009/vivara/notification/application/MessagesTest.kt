package io.github.adrianrevilla009.vivara.notification.application

import io.github.adrianrevilla009.vivara.notification.domain.AppointmentChange
import io.github.adrianrevilla009.vivara.notification.domain.AppointmentNews
import io.github.adrianrevilla009.vivara.notification.domain.BookingChange
import io.github.adrianrevilla009.vivara.notification.domain.BookingId
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.EmailAddress
import io.github.adrianrevilla009.vivara.notification.domain.Kind
import io.github.adrianrevilla009.vivara.notification.domain.Language
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.MessageState
import io.github.adrianrevilla009.vivara.notification.domain.Preferences
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class MessagesTest {
    private val office = Office()
    private val operator = Actor.Operator(ActorId.new())

    private fun send() = office.send.sendDue(Channel.EMAIL)

    @Test
    fun `a booking is confirmed at once and reminded of a day before`() {
        office.introduce()
        office.plan.hear(office.news(BookingChange.BOOKED))

        send() shouldBe 1
        office.sent shouldContainExactly listOf("ana@example.com: Booking confirmed: Yoga")
        office.time.advance(Duration.ofDays(2) - Duration.ofSeconds(1))
        send() shouldBe 0
        office.time.advance(Duration.ofSeconds(1))
        send() shouldBe 1
        office.sent.last() shouldBe "ana@example.com: Reminder: Yoga"
        send() shouldBe 0
    }

    @Test
    fun `a cancelled booking is not reminded of`() {
        office.introduce()
        office.plan.hear(office.news(BookingChange.BOOKED))
        send()

        office.plan.hear(office.news(BookingChange.CANCELLED, revision = 2))

        office.states() shouldContainExactly
            listOf(Kind.CONFIRMED to MessageState.SENT, Kind.REMINDER to MessageState.CANCELLED)
    }

    @Test
    fun `a cancelled appointment reminds neither of the two`() {
        val other = Reader(office.ana.tenant, ActorId.new())
        val booked = office.news(BookingChange.BOOKED)
        val news =
            AppointmentNews(
                booked.booking,
                1,
                listOf(office.ana, other),
                other.person,
                AppointmentChange.BOOKED,
                booked.about.copy(place = ""),
            )
        office.introduce()
        office.plan.hear(news)
        send()
        office.sent shouldContainExactly listOf("ana@example.com: New appointment: Yoga")

        office.plan.hear(news.copy(revision = 2, by = office.ana.person, change = AppointmentChange.CANCELLED))

        val waiting = office.messages.values.filter { it.state == MessageState.PENDING }
        waiting.map { it.reader to it.kind }.distinct() shouldContainExactly
            listOf(other to Kind.APPOINTMENT_CANCELLED)
    }

    @Test
    fun `repeated and old news change nothing`() {
        office.plan.hear(office.news(BookingChange.CANCELLED, revision = 2))
        office.plan.hear(office.news(BookingChange.BOOKED, revision = 1))
        office.messages.values.shouldBeEmpty()

        repeat(2) { office.plan.hear(office.news(BookingChange.PROMOTED, revision = 3)) }
        office.states().map { it.first } shouldContainExactly listOf(Kind.PROMOTED, Kind.REMINDER)
    }

    @Test
    fun `whoever moves up or loses a class hears at once, even at night`() {
        office.introduce()
        office.time.advance(Duration.ofHours(12))
        office.plan.hear(office.news(BookingChange.PROMOTED))
        send()
        office.plan.hear(office.news(BookingChange.CLASS_CANCELLED, revision = 2))
        send()

        office.sent.map { it.substringAfter(": ") } shouldContainExactly
            listOf("You have a place: Yoga", "Class cancelled: Yoga")
    }

    @Test
    fun `a reminder in quiet hours comes when they end`() {
        office.introduce()
        // Class at 02:00 of Thursday, so the reminder is due at 02:00 of Wednesday.
        office.plan.hear(office.news(BookingChange.BOOKED, startsIn = Duration.ofHours(62)))
        send()
        office.time.advance(Duration.ofHours(38))
        send()
        office.sent shouldHaveSize 1

        office.time.advance(Duration.ofHours(6))
        send()

        office.sent.last() shouldBe "ana@example.com: Reminder: Yoga"
        office.messages.values
            .last { it.channel == Channel.EMAIL }
            .attempts shouldBe 1
    }

    @Test
    fun `a failing server is tried five times, then an operator can try again`() {
        office.introduce()
        office.plan.hear(office.news(BookingChange.BOOKED))
        office.answer = Delivery.Failed("no answer")

        val tried = generateSequence { office.time.advance(Duration.ofMinutes(1)).let { send() } }.take(240).sum()

        tried shouldBe 5
        office.tally.groupingBy { it }.eachCount() shouldBe mapOf("EMAIL retried" to 4, "EMAIL failed" to 1)
        val failed = office.operate.failed(operator, null, 10).single()
        failed.reason shouldBe "no answer"
        office.answer = Delivery.Done
        office.operate.retry(operator, failed.message.id) shouldBe Outcome.success(Unit)
        send() shouldBe 1
        office.sent shouldHaveSize 1
        office.trail shouldContainExactly listOf("listed", "retried")
        office.operate.retry(operator, failed.message.id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        office.operate.retry(operator, MessageId(UuidV7.generate())) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `a message is not lost when the server comes back`() {
        office.introduce()
        office.plan.hear(office.news(BookingChange.BOOKED))
        office.answer = Delivery.Failed("no answer")
        send()
        send() shouldBe 0
        office.answer = Delivery.Done
        office.time.advance(Duration.ofMinutes(1))

        send() shouldBe 1
        office.sent shouldHaveSize 1
    }

    @Test
    fun `preferences count when a message leaves, not when it is planned`() {
        office.plan.hear(office.news(BookingChange.BOOKED))
        office.keep.prefer(office.ana, Preferences()) shouldBe Outcome.failure(Refusal.UNKNOWN_PERSON)
        office.introduce()
        office.keep.prefer(office.ana, Preferences(email = false, remindBefore = Duration.ofHours(2)))

        send()
        office.states().first() shouldBe (Kind.CONFIRMED to MessageState.SKIPPED)
        office.keep.prefer(office.ana, Preferences(quiet = null, remindBefore = Duration.ofHours(2)))
        office.time.advance(Duration.ofHours(70) - Duration.ofSeconds(1))
        send() shouldBe 0
        office.time.advance(Duration.ofSeconds(1))
        send() shouldBe 1
    }

    @Test
    fun `signing in again keeps preferences and updates the address`() {
        office.introduce()
        val quiet = Preferences(push = false)
        office.keep.prefer(office.ana, quiet)
        office.keep.introduce(office.ana, EmailAddress("new@example.com"), Language.SPANISH, Office.MADRID)
        office.keep.preferences(office.ana) shouldBe quiet

        office.plan.hear(office.news(BookingChange.BOOKED))
        send()

        office.sent shouldContainExactly listOf("new@example.com: Reserva confirmada: Yoga")
    }

    @Test
    fun `without an address or a browser nothing is sent`() {
        office.introduce(email = null)
        office.plan.hear(office.news(BookingChange.BOOKED))

        Channel.entries.forEach { office.send.sendDue(it) }

        office.sent.shouldBeEmpty()
        Channel.entries.forEach { office.states(it).first().second shouldBe MessageState.SKIPPED }
    }

    @Test
    fun `every browser gets a push and those that are gone are forgotten`() {
        office.introduce()
        val (phone, laptop) = listOf("phone", "laptop").map(office::browser)
        listOf(phone, laptop).forEach { office.keep.subscribe(office.ana, it) shouldBe Outcome.success(it.id) }
        office.answers[phone] = Delivery.Gone
        office.plan.hear(office.news(BookingChange.BOOKED))

        office.send.sendDue(Channel.PUSH)
        office.states(Channel.PUSH).first().second shouldBe MessageState.SENT
        office.sent shouldHaveSize 1

        // The phone would answer now, but it is not asked any more.
        office.answers.clear()
        office.plan.hear(office.news(BookingChange.CLASS_CANCELLED, revision = 2))
        office.send.sendDue(Channel.PUSH)
        office.sent shouldHaveSize 2
        office.keep.unsubscribe(office.ana, laptop.id)
        office.plan.hear(office.news(BookingChange.BOOKED, booking = BookingId(UuidV7.generate())))
        office.send.sendDue(Channel.PUSH)
        office.sent shouldHaveSize 2
    }

    @Test
    fun `a push is tried again only while no browser has it`() {
        office.introduce()
        val (phone, laptop) = listOf("phone", "laptop").map(office::browser)
        listOf(phone, laptop).forEach { office.keep.subscribe(office.ana, it) }
        office.answers[laptop] = Delivery.Failed("busy")
        office.plan.hear(office.news(BookingChange.BOOKED))

        office.send.sendDue(Channel.PUSH)

        office.states(Channel.PUSH).first().second shouldBe MessageState.SENT
        office.answers[phone] = Delivery.Failed("busy")
        office.plan.hear(office.news(BookingChange.CLASS_CANCELLED, revision = 2))
        office.send.sendDue(Channel.PUSH)

        office.tally shouldContainExactly listOf("PUSH sent", "PUSH retried")
        office.sent shouldContainExactly listOf("/phone: Booking confirmed: Yoga")
    }

    @Test
    fun `a push speaks the language of the person`() {
        office.keep.introduce(office.ana, null, Language.SPANISH, Office.MADRID)
        office.keep.subscribe(office.ana, office.browser("phone"))
        office.plan.hear(office.news(BookingChange.PROMOTED))

        office.send.sendDue(Channel.PUSH)

        office.sent shouldContainExactly listOf("/phone: Tienes plaza: Yoga")
    }

    @Test
    fun `a failed message about a cancelled booking cannot be sent again`() {
        office.introduce()
        office.plan.hear(office.news(BookingChange.BOOKED))
        office.answer = Delivery.Failed("no answer")
        repeat(240) { office.time.advance(Duration.ofMinutes(1)).also { send() } }
        val failed = office.operate.failed(operator, null, 10).single()

        office.plan.hear(office.news(BookingChange.CANCELLED, revision = 2))

        office.operate.retry(operator, failed.message.id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `old news about somebody who came back changes nothing`() {
        val left = office.time.now()
        office.time.advance(Duration.ofMinutes(1))
        office.keep.follow(office.ana, here = true, office.time.now())
        office.introduce()

        office.keep.follow(office.ana, here = false, left)

        office.keep.prefer(office.ana, Preferences()) shouldBe Outcome.success(Unit)
    }

    @Test
    fun `only so many browsers`() {
        office.keep.subscribe(office.ana, office.browser("x")) shouldBe Outcome.failure(Refusal.UNKNOWN_PERSON)
        office.introduce()
        repeat(KeepContacts.MOST_BROWSERS) { office.keep.subscribe(office.ana, office.browser("$it")) }

        office.keep.subscribe(office.ana, office.browser("x")) shouldBe Outcome.failure(Refusal.TOO_MANY)
        office.browser("0").let { office.keep.subscribe(office.ana, it) shouldBe Outcome.success(it.id) }
    }

    @Test
    fun `who leaves the tenant is forgotten, and old messages are too`() {
        office.introduce()
        office.plan.hear(office.news(BookingChange.BOOKED))

        office.keep.follow(office.ana, here = false, office.time.now())

        office.states().map { it.second }.toSet() shouldBe setOf(MessageState.CANCELLED)
        // The token still works for some minutes.
        office.introduce()
        office.keep.prefer(office.ana, Preferences()) shouldBe Outcome.failure(Refusal.UNKNOWN_PERSON)
        office.time.advance(Duration.ofDays(33))
        office.send.forgetOld()
        office.messages.values shouldHaveSize 4
        office.time.advance(Duration.ofSeconds(1))
        office.send.forgetOld()
        office.messages.values.shouldBeEmpty()
    }
}
