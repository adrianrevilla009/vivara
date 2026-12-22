package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationId
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationStatus
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationToken
import io.github.adrianrevilla009.vivara.tenant.domain.Language
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.TenantName
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.TenantType
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.jupiter.api.Test
import org.springframework.mail.MailSendException
import org.springframework.mail.SimpleMailMessage
import org.springframework.mail.javamail.JavaMailSender
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture.runAsync
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SmtpInvitationMailTest {
    private val sender = mockk<JavaMailSender>()
    private val mail =
        SmtpInvitationMail(sender, InvitationMailProperties("no-reply@app.test", "https://app.test/join"))
    private val token = InvitationToken(TenantId.new(), InvitationId(UuidV7.generate()), "a-secret")

    private fun send(language: Language) {
        val name = TenantName.of("Gym").shouldNotBeNull()
        val tenant =
            Tenant(
                token.tenantId,
                name,
                TenantType.GYM,
                Plan.STARTER,
                ZoneOffset.UTC,
                language,
                TenantStatus.ACTIVE,
                Instant.EPOCH,
            )
        val email = EmailAddress.of("ana@example.com").shouldNotBeNull()
        val hash = token.hash()
        mail.send(
            Invitation(
                token.invitationId,
                tenant.id,
                email,
                Role.CLIENT,
                hash,
                InvitationStatus.PENDING,
                Instant.EPOCH,
                invitedBy = null,
            ),
            tenant,
            token,
        )
    }

    @Test
    fun `the mail speaks the tenant's language and carries the link`() {
        val sent = slot<SimpleMailMessage>()
        every { sender.send(capture(sent)) } returns Unit

        send(Language.SPANISH)
        sent.captured.subject shouldBe "Te han invitado a Gym en Vivara"
        sent.captured.to
            .orEmpty()
            .toList() shouldContainExactly listOf("ana@example.com")
        sent.captured.text.orEmpty() shouldContain "https://app.test/join#${token.reveal()}\n"

        send(Language.ENGLISH)
        sent.captured.subject shouldBe "You are invited to Gym on Vivara"
    }

    @Test
    fun `a failed delivery is a temporary problem and does not quote the address`() {
        every { sender.send(any<SimpleMailMessage>()) } throws MailSendException("550 ana@example.com unknown")

        val failure = shouldThrow<PlatformException> { send(Language.ENGLISH) }

        failure.code shouldBe PlatformErrors.UNAVAILABLE
        failure.stackTraceToString() shouldNotContain "ana@example.com"
    }

    @Test
    fun `while two mails are on their way, a third is refused instead of waiting`() {
        val (sending, slow) = CountDownLatch(2) to CountDownLatch(1)
        every { sender.send(any<SimpleMailMessage>()) } answers {
            sending.countDown()
            slow.await(10, TimeUnit.SECONDS)
        }
        val two = List(2) { runAsync { send(Language.ENGLISH) } }
        sending.await(10, TimeUnit.SECONDS)

        shouldThrow<PlatformException> { send(Language.ENGLISH) }.code shouldBe PlatformErrors.UNAVAILABLE

        slow.countDown()
        two.forEach { it.join() }
        send(Language.ENGLISH)
    }
}
