package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.notification.application.Delivery
import io.github.adrianrevilla009.vivara.notification.application.Mail
import io.github.adrianrevilla009.vivara.notification.domain.Contact
import io.github.adrianrevilla009.vivara.notification.domain.Language
import io.github.adrianrevilla009.vivara.notification.domain.Page
import io.github.adrianrevilla009.vivara.notification.domain.Text
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.mail.MailException
import org.springframework.mail.SimpleMailMessage
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.stereotype.Component

@ConfigurationProperties("vivara.mail")
data class MailProperties(
    val from: String,
    /** Address of the web app, without a slash at the end. */
    val appUrl: String,
)

/** Plain text: it arrives everywhere and nothing in it can be mistaken for a trap. */
@Component
@EnableConfigurationProperties(MailProperties::class)
class SmtpMail(
    private val sender: JavaMailSender,
    private val properties: MailProperties,
) : Mail {
    @Suppress("SwallowedException") // it may quote the address, so only its kind is kept
    override fun send(
        contact: Contact,
        text: Text,
    ): Delivery {
        val message =
            SimpleMailMessage().apply {
                from = properties.from
                setTo(checkNotNull(contact.email).value)
                subject = text.subject
                this.text = text.body + footer(contact.language, text.page)
            }
        return try {
            sender.send(message)
            Delivery.Done
        } catch (failure: MailException) {
            LOG.warn("A mail was not sent: {}", failure.javaClass.simpleName)
            Delivery.Failed("mail server: ${failure.javaClass.simpleName}")
        }
    }

    private fun footer(
        language: Language,
        page: Page,
    ): String {
        val spanish = language == Language.SPANISH
        val (mine, path) =
            when (page) {
                Page.BOOKINGS -> (if (spanish) "Tus reservas" else "Your bookings") to "/bookings"
                Page.APPOINTMENTS -> (if (spanish) "Tus citas" else "Your appointments") to "/appointments"
                Page.MESSAGES -> (if (spanish) "Tus mensajes" else "Your messages") to "/messages"
            }
        val choose = if (spanish) "Elige qué avisos recibes" else "Choose which messages you get"
        val url = properties.appUrl
        return "\n\n$mine: $url$path\n\n--\n$choose: $url/notifications\n"
    }

    private companion object {
        val LOG = LoggerFactory.getLogger(SmtpMail::class.java)
    }
}
