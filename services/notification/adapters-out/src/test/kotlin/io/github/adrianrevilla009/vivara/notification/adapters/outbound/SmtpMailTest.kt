package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.notification.application.Delivery
import io.github.adrianrevilla009.vivara.notification.domain.Contact
import io.github.adrianrevilla009.vivara.notification.domain.EmailAddress
import io.github.adrianrevilla009.vivara.notification.domain.Language
import io.github.adrianrevilla009.vivara.notification.domain.Page
import io.github.adrianrevilla009.vivara.notification.domain.Text
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.slot
import org.junit.jupiter.api.Test
import org.springframework.mail.MailSendException
import org.springframework.mail.SimpleMailMessage
import org.springframework.mail.javamail.JavaMailSender
import java.time.ZoneOffset

class SmtpMailTest {
    private val sender = mockk<JavaMailSender>()
    private val mail = SmtpMail(sender, MailProperties("no-reply@app.test", "https://app.test"))

    private fun send(
        language: Language,
        page: Page = Page.BOOKINGS,
    ) = mail.send(Contact(EmailAddress("ana@example.com"), language, ZoneOffset.UTC), Text("Yoga", "At nine", page))

    @Test
    fun `a mail says what it is about and how to stop more`() {
        val sent = slot<SimpleMailMessage>()
        justRun { sender.send(capture(sent)) }

        send(Language.ENGLISH) shouldBe Delivery.Done

        sent.captured.to?.toList() shouldBe listOf("ana@example.com")
        sent.captured.subject shouldBe "Yoga"
        sent.captured.text shouldBe
            "At nine\n\nYour bookings: https://app.test/bookings\n\n--\n" +
            "Choose which messages you get: https://app.test/notifications\n"
        send(Language.SPANISH)
        sent.captured.text.orEmpty() shouldContain "Elige qué avisos recibes"

        send(Language.ENGLISH, Page.APPOINTMENTS)
        sent.captured.text.orEmpty() shouldContain "Your appointments: https://app.test/appointments\n"
        send(Language.SPANISH, Page.MESSAGES)
        sent.captured.text.orEmpty() shouldContain "Tus mensajes: https://app.test/messages\n"
    }

    @Test
    fun `a failure keeps the address to itself`() {
        every { sender.send(any<SimpleMailMessage>()) } throws MailSendException("no such user ana@example.com")

        send(Language.ENGLISH) shouldBe Delivery.Failed("mail server: MailSendException")
    }
}
