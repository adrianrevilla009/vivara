package io.github.adrianrevilla009.vivara.integration.application

import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Proves to a receiver that a message comes from here, as the specification of Standard Webhooks says. */
@JvmInline
value class SigningSecret(
    val value: String,
) {
    init {
        require(value.startsWith(PREFIX) && value.length > PREFIX.length) { "No secret of a webhook" }
    }

    /** The text of the header `webhook-signature`. */
    fun sign(
        id: String,
        at: Instant,
        body: String,
    ): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(Base64.getDecoder().decode(value.removePrefix(PREFIX)), ALGORITHM))
        val signature = mac.doFinal("$id.${at.epochSecond}.$body".toByteArray())
        return "v1," + Base64.getEncoder().encodeToString(signature)
    }

    /** It must not end up in a log. */
    override fun toString(): String = "SigningSecret"

    companion object {
        private const val PREFIX = "whsec_"
        private const val ALGORITHM = "HmacSHA256"
        private const val LENGTH = 32
        private val random = SecureRandom()

        fun generate() =
            SigningSecret(PREFIX + Base64.getEncoder().encodeToString(ByteArray(LENGTH).also(random::nextBytes)))
    }
}
