package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.tenant.application.InvitationMail
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationToken
import io.github.adrianrevilla009.vivara.tenant.domain.Language
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.mail.MailException
import org.springframework.mail.SimpleMailMessage
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.stereotype.Component
import java.util.concurrent.Semaphore

@ConfigurationProperties("vivara.invitations")
data class InvitationMailProperties(
    val from: String,
    /** Page of the web app that accepts invitations. */
    val acceptUrl: String,
)

/** Plain text on purpose. It stays in this service: the link is a secret that no table or topic may hold (ADR 0012). */
@Component
@EnableConfigurationProperties(InvitationMailProperties::class)
class SmtpInvitationMail(
    private val sender: JavaMailSender,
    private val properties: InvitationMailProperties,
) : InvitationMail {
    private val lines = Semaphore(MAX_AT_ONCE)

    @Suppress("SwallowedException") // it may quote the address, so only its kind is kept
    override fun send(
        invitation: Invitation,
        tenant: Tenant,
        token: InvitationToken,
    ) {
        // After the #, so the secret never reaches a server log or a referrer header.
        val link = "${properties.acceptUrl}#${token.reveal()}"
        val message =
            SimpleMailMessage().apply {
                from = properties.from
                setTo(invitation.email.value)
                subject = subject(tenant)
                text = text(tenant, link)
            }
        // Each mail holds a database connection until it is out; a slow server must leave some for others.
        if (!lines.tryAcquire()) throw unavailable()
        try {
            sender.send(message)
        } catch (failure: MailException) {
            throw unavailable().also { it.addSuppressed(IllegalStateException(failure.javaClass.name)) }
        } finally {
            lines.release()
        }
    }

    private fun unavailable() =
        PlatformException(PlatformErrors.UNAVAILABLE, "The invitation could not be sent. Try again later.")

    private fun subject(tenant: Tenant) =
        when (tenant.language) {
            Language.SPANISH -> "Te han invitado a ${tenant.name} en Vivara"
            Language.ENGLISH -> "You are invited to ${tenant.name} on Vivara"
        }

    private fun text(
        tenant: Tenant,
        link: String,
    ) = when (tenant.language) {
        Language.SPANISH -> {
            """
            |${tenant.name} te invita a unirte en Vivara.
            |
            |Acepta la invitación aquí, en los próximos 7 días:
            |$link
            |
            |Si no la esperabas, ignora este correo.
            |
            """.trimMargin()
        }

        Language.ENGLISH -> {
            """
            |${tenant.name} invites you to join on Vivara.
            |
            |Accept the invitation here within 7 days:
            |$link
            |
            |If you did not expect it, ignore this email.
            |
            """.trimMargin()
        }
    }

    private companion object {
        const val MAX_AT_ONCE = 2
    }
}
