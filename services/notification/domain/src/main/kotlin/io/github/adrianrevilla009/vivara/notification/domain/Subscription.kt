package io.github.adrianrevilla009.vivara.notification.domain

import java.net.URI
import java.util.Base64
import java.util.UUID

/**
 * Where a browser takes messages, and the keys they are encrypted with. Whoever knows
 * the address can try to write to it, so it stays out of logs.
 */
class Subscription private constructor(
    val endpoint: URI,
    val key: ByteArray,
    val secret: ByteArray,
) {
    /** The same browser gives the same id. */
    val id: UUID get() = UUID.nameUUIDFromBytes(endpoint.toString().toByteArray())

    override fun toString() = "Subscription($id)"

    companion object {
        /** A point of the curve P-256, uncompressed. */
        private const val KEY_LENGTH = 65
        private const val UNCOMPRESSED: Byte = 4
        private const val SECRET_LENGTH = 16
        private const val LONGEST = 1000

        /**
         * Null when it is none, or when its address is not one of the [hosts] (`*.` stands
         * for any one name before the rest). The address comes from outside, and this service would call it.
         */
        fun of(
            endpoint: String,
            key: String,
            secret: String,
            hosts: Collection<String>,
        ): Subscription? {
            val address = runCatching { URI(endpoint) }.getOrNull()
            val keyBytes = decoded(key)
            val secretBytes = decoded(secret)
            val known = address != null && endpoint.length <= LONGEST && isKnown(address, hosts)
            val keysFit =
                keyBytes?.size == KEY_LENGTH && keyBytes[0] == UNCOMPRESSED && secretBytes?.size == SECRET_LENGTH
            return if (known && keysFit) Subscription(address, keyBytes, secretBytes) else null
        }

        private fun isKnown(
            address: URI,
            hosts: Collection<String>,
        ): Boolean {
            val host = address.host?.lowercase()
            val plain = address.scheme == "https" && address.userInfo == null && address.port == -1
            return plain && host != null &&
                hosts.any { if (it.startsWith("*.")) host.endsWith(it.drop(1)) else host == it }
        }

        private fun decoded(text: String): ByteArray? =
            runCatching { Base64.getUrlDecoder().decode(text.trimEnd('=')) }.getOrNull()
    }
}
