package io.github.adrianrevilla009.vivara.notification.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

class MessageTest {
    private val madrid = ZoneId.of("Europe/Madrid")
    private val start = Instant.parse("2026-06-10T07:00:00Z")
    private val about = ClassFacts("Yoga", "Centro", madrid, start)
    private val reader = Reader(TenantId.new(), ActorId.new())
    private val contact = Contact(EmailAddress("ana@example.com"), Language.SPANISH, madrid)
    private val dayBefore = start - Duration.ofDays(1)

    private fun message(
        kind: Kind,
        channel: Channel = Channel.EMAIL,
        attempts: Int = 1,
    ) = Message(
        MessageId(UuidV7.generate()),
        reader,
        BookingId(UuidV7.generate()),
        kind,
        channel,
        about,
        dayBefore,
        attempts = attempts,
    )

    private fun news(change: BookingChange) =
        BookingNews(
            BookingId(UuidV7.generate()),
            1,
            reader,
            change,
            about,
        ).calls(reader, Duration.ofHours(24), dayBefore - HOUR)

    @Test
    fun `quiet hours may go past midnight`() {
        val night = QuietHours(LocalTime.of(22, 0), LocalTime.of(8, 0))

        fun end(
            at: String,
            hours: QuietHours = night,
        ) = hours.endAfter(Instant.parse(at), madrid)?.toString()

        end("2026-06-09T19:59:59Z") shouldBe null
        end("2026-06-09T20:00:00Z") shouldBe "2026-06-10T06:00:00Z"
        end("2026-06-10T03:00:00Z") shouldBe "2026-06-10T06:00:00Z"
        end("2026-06-10T06:00:00Z") shouldBe null
        val siesta = QuietHours(LocalTime.of(14, 0), LocalTime.of(16, 0))
        end("2026-06-10T12:30:00Z", siesta) shouldBe "2026-06-10T14:00:00Z"
        end("2026-06-10T14:00:00Z", siesta) shouldBe null
        shouldThrow<IllegalArgumentException> { QuietHours(LocalTime.NOON, LocalTime.NOON) }
        shouldThrow<IllegalArgumentException> { Preferences(remindBefore = Duration.ofMinutes(59)) }
        shouldThrow<IllegalArgumentException> { Preferences(remindBefore = Duration.ofHours(73)) }
    }

    @Test
    fun `a reminder waits for the end of quiet hours unless the class begins before`() {
        val night = Instant.parse("2026-06-10T03:00:00Z")
        val reminder = message(Kind.REMINDER)

        reminder.departure(contact, night) shouldBe Departure.Wait(Instant.parse("2026-06-10T06:00:00Z"))
        val early = reminder.copy(about = about.copy(startsAt = Instant.parse("2026-06-10T05:00:00Z")))
        early.departure(contact, night) shouldBe Departure.Go(contact)
        message(Kind.CLASS_CANCELLED).departure(contact, night) shouldBe Departure.Go(contact)
        val awake = contact.copy(preferences = Preferences(quiet = null))
        reminder.departure(awake, night) shouldBe Departure.Go(awake)
        message(Kind.APPOINTMENT_REMINDER).departure(contact, night) shouldBe reminder.departure(contact, night)
    }

    @Test
    fun `nothing goes to who does not want it, is unknown, or when it is too late`() {
        val noMail = contact.copy(preferences = Preferences(email = false))
        val noPush = contact.copy(preferences = Preferences(push = false))

        message(Kind.CONFIRMED).departure(noMail, dayBefore) shouldBe Departure.Skip
        message(Kind.CONFIRMED, Channel.PUSH).departure(noMail, dayBefore) shouldBe Departure.Go(noMail)
        message(Kind.CONFIRMED, Channel.PUSH).departure(noPush, dayBefore) shouldBe Departure.Skip
        message(Kind.CONFIRMED).departure(null, dayBefore) shouldBe Departure.Skip
        message(Kind.REMINDER).departure(contact, start) shouldBe Departure.Skip
        message(Kind.CLASS_CANCELLED).departure(contact, start) shouldBe Departure.Go(contact)
        message(Kind.CLASS_CANCELLED).departure(contact, start + Duration.ofDays(1)) shouldBe Departure.Skip
    }

    @Test
    fun `attempts have growing pauses and an end`() {
        fun pause(attempts: Int) =
            message(Kind.CONFIRMED, attempts = attempts).retryAt(dayBefore)?.let { Duration.between(dayBefore, it) }

        List(5) { pause(it + 1) } shouldBe Message.PAUSES + null
        Message.PAUSES.zipWithNext().all { (first, second) -> first < second } shouldBe true
        // A last attempt after the class would help nobody.
        message(Kind.REMINDER, attempts = 2).retryAt(start - Duration.ofMinutes(5)) shouldBe null
    }

    @Test
    fun `a booking calls for its messages`() {
        val reminder = Kind.REMINDER to dayBefore
        val now = dayBefore - HOUR

        news(BookingChange.BOOKED) shouldContainExactly listOf(Kind.CONFIRMED to now, reminder)
        news(BookingChange.PROMOTED) shouldContainExactly listOf(Kind.PROMOTED to now, reminder)
        news(BookingChange.CLASS_CANCELLED) shouldContainExactly listOf(Kind.CLASS_CANCELLED to now)
        listOf(
            BookingChange.WAITING,
            BookingChange.CANCELLED,
            BookingChange.LATE_CANCELLED,
            BookingChange.ATTENDED,
            BookingChange.MISSED,
        ).flatMap(::news).shouldBeEmpty()
    }

    @Test
    fun `who books late gets no reminder on top`() {
        val news = BookingNews(BookingId(UuidV7.generate()), 1, reader, BookingChange.BOOKED, about)

        news.calls(reader, Duration.ofHours(24), dayBefore).map { it.first } shouldContainExactly listOf(Kind.CONFIRMED)
        news.calls(reader, Duration.ofHours(24), start).shouldBeEmpty()
        val calledOff = news.copy(change = BookingChange.CLASS_CANCELLED)
        calledOff.calls(reader, HOUR, start).map { it.first } shouldContainExactly listOf(Kind.CLASS_CANCELLED)
    }

    @Test
    fun `every message has words in both languages, in the time of the place`() {
        val spanish = Kind.entries.map { Wording.of(it, about, Language.SPANISH) }
        val english = Kind.entries.map { Wording.of(it, about, Language.ENGLISH) }

        (spanish + english).map { it.subject }.toSet().size shouldBe 14
        spanish[Kind.REMINDER.ordinal] shouldBe
            Text("Recordatorio: Yoga", "Yoga\nmiércoles, 10 de junio, 09:00\nCentro")
        english[Kind.REMINDER.ordinal] shouldBe Text("Reminder: Yoga", "Yoga\nWednesday, 10 June, 09:00\nCentro")
    }

    @Test
    fun `an appointment is news for both, but not what they did themselves`() {
        val other = Reader(reader.tenant, ActorId.new())
        val now = dayBefore - HOUR
        val news =
            AppointmentNews(
                BookingId(UuidV7.generate()),
                1,
                listOf(other, reader),
                reader.person,
                AppointmentChange.BOOKED,
                about.copy(place = ""),
            )

        fun calls(
            news: AppointmentNews,
            reader: Reader,
        ) = news.calls(reader, Duration.ofHours(24), now)

        val reminder = Kind.APPOINTMENT_REMINDER to dayBefore
        calls(news, other) shouldContainExactly listOf(Kind.APPOINTMENT_BOOKED to now, reminder)
        calls(news, reader) shouldContainExactly listOf(reminder)
        val off = news.copy(change = AppointmentChange.CANCELLED)
        calls(off, reader).shouldBeEmpty()
        calls(off, other) shouldContainExactly listOf(Kind.APPOINTMENT_CANCELLED to now)
        calls(off.copy(by = null), reader) shouldContainExactly listOf(Kind.APPOINTMENT_CANCELLED to now)
        listOf(AppointmentChange.STARTED, AppointmentChange.ENDED)
            .flatMap { calls(news.copy(change = it), other) }
            .shouldBeEmpty()
        Wording.of(Kind.APPOINTMENT_BOOKED, news.about, Language.ENGLISH) shouldBe
            Text("New appointment: Yoga", "Yoga\nWednesday, 10 June, 09:00\nVideo call", Page.APPOINTMENTS)
    }

    @Test
    fun `messages that wait are told without what they say, and not at night`() {
        val now = Instant.parse("2026-06-09T22:00:00Z") // midnight in Madrid
        val eva = about.copy(name = "Eva", place = "", startsAt = now + WaitingNews.NEWS_FOR)
        val news = WaitingNews(BookingId(UuidV7.generate()), 3, reader, eva)

        news.calls(reader, Duration.ofHours(24), now) shouldContainExactly listOf(Kind.MESSAGES_WAITING to now)
        news.calls(reader, Duration.ofHours(24), now + WaitingNews.NEWS_FOR).shouldBeEmpty()
        Wording.of(Kind.MESSAGES_WAITING, eva, Language.ENGLISH) shouldBe
            Text("You have a message: Eva", "Open the app to read it.", Page.MESSAGES)
        Wording.of(Kind.MESSAGES_WAITING, eva, Language.SPANISH) shouldBe
            Text("Tienes un mensaje: Eva", "Abre la aplicación para leerlo.", Page.MESSAGES)
        Kind.entries.filter { it.canWait } shouldContainExactly
            listOf(Kind.REMINDER, Kind.APPOINTMENT_REMINDER, Kind.MESSAGES_WAITING)
    }

    @Test
    fun `addresses are checked and never written out`() {
        EmailAddress.of("ana@example.com").toString() shouldBe "***"
        listOf("ana", "ana@", "a b@example.com", "a@example.com,b@example.com", "a@x\r\nBcc: b@y").forEach {
            EmailAddress.of(it) shouldBe null
        }
        Language.of("es") shouldBe Language.SPANISH
        Language.of("fr") shouldBe null
    }

    private companion object {
        val HOUR: Duration = Duration.ofHours(1)
    }
}
