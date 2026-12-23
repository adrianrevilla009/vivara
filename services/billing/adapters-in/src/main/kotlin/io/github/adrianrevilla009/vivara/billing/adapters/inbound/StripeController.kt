package io.github.adrianrevilla009.vivara.billing.adapters.inbound

import com.stripe.exception.SignatureVerificationException
import com.stripe.net.Webhook
import io.github.adrianrevilla009.vivara.billing.application.Message
import io.github.adrianrevilla009.vivara.billing.application.ProviderFailure
import io.github.adrianrevilla009.vivara.billing.application.Refusal
import io.github.adrianrevilla009.vivara.billing.application.Subject
import io.github.adrianrevilla009.vivara.billing.application.TakeNews
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/** Stripe signs what it says about us with one secret and what it says about our tenants' accounts with another. */
data class SigningSecrets(
    val platform: String,
    val accounts: String,
) {
    init {
        require(platform.isNotBlank() && accounts.isNotBlank()) { "Without a secret anybody could send messages" }
    }

    override fun toString() = "SigningSecrets(hidden)"
}

/**
 * Takes the place of a token: only what Stripe signed in the last minutes is read. Of
 * the message only the name of what changed is used; the rest is asked for (ADR 0013).
 */
@RestController
class StripeController(
    private val take: TakeNews,
    private val secrets: SigningSecrets,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val json = JsonMapper()

    @PostMapping("/v1/stripe-events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun receive(
        @RequestHeader("Stripe-Signature") signature: String,
        text: HttpServletRequest,
    ) {
        val body = text.inputStream.readNBytes(MOST_BYTES + 1)
        if (body.size > MOST_BYTES) throw invalid("The message is too long.")
        receive(signature, body.decodeToString())
    }

    private fun receive(
        signature: String,
        body: String,
    ) {
        val event = read(body)
        val account = event.path("account").asString("").takeIf { it.isNotEmpty() }
        // Whom it claims to be about only decides which secret has to prove it.
        if (!isSigned(body, signature, if (account == null) secrets.platform else secrets.accounts)) {
            throw invalid("The signature is not valid.")
        }
        val subject = SUBJECTS.entries.find { event.text("type").startsWith(it.key) }?.value
        if (subject == null) return
        val about = event.path("data").path("object").text("id")
        try {
            take.take(Message(event.text("id"), subject, about, account?.let(::AccountRef)))
        } catch (failure: ProviderFailure) {
            log.warn("Stripe will send {} again: {}", event.text("id"), failure.message)
            throw problem(Refusal.PROVIDER_AWAY)
        }
    }

    private fun read(body: String): JsonNode =
        runCatching { json.readTree(body) }.getOrElse { throw invalid("The message is no JSON.") }

    private fun invalid(why: String) = PlatformException(PlatformErrors.INVALID_REQUEST, why)

    private fun isSigned(
        body: String,
        signature: String,
        secret: String,
    ): Boolean =
        try {
            Webhook.Signature.verifyHeader(body, signature, secret, TOLERANCE_SECONDS)
        } catch (_: SignatureVerificationException) {
            false
        }

    private fun JsonNode.text(field: String): String = path(field).asString("")

    private companion object {
        /** The gateway asks nobody for a token here, so a stranger could send anything. */
        const val MOST_BYTES = 512 * 1024
        const val TOLERANCE_SECONDS = 300L
        val SUBJECTS =
            mapOf(
                "invoice." to Subject.INVOICE,
                "checkout.session." to Subject.CHECKOUT,
                "customer.subscription." to Subject.SUBSCRIPTION,
                "account.updated" to Subject.ACCOUNT,
                "charge.refunded" to Subject.CHARGE,
            )
    }
}
