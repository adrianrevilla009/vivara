package io.github.adrianrevilla009.vivara.platform.idempotency

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.JdbcOperations
import java.security.MessageDigest

/** The client's name for one attempt at a command, sent as `Idempotency-Key`. */
@JvmInline
value class IdempotencyKey(
    val value: String,
) {
    init {
        require(FORMAT.matches(value)) { "An idempotency key has 8 to 128 letters, digits, '-', '_', '.' or ':'" }
    }

    override fun toString(): String = value

    private companion object {
        val FORMAT = Regex("^[A-Za-z0-9._:-]{8,128}$")
    }
}

/** Identifies who asks and what for, so a key reused for something else is noticed. */
@JvmInline
value class Fingerprint private constructor(
    val value: String,
) {
    companion object {
        fun of(
            actor: Actor,
            vararg parts: String,
        ): Fingerprint {
            // The length prefix keeps ("ab", "c") and ("a", "bc") apart.
            val text = (listOf(actor.toString()) + parts).joinToString("") { "${it.length}:$it" }
            val hash = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            return Fingerprint(hash.joinToString("") { "%02x".format(it) })
        }
    }
}

/** The key was already used for a different command. */
data object KeyReused

/**
 * Runs a command once per tenant and key and remembers its result. It must
 * run inside the command's tenant transaction: key and change then commit
 * together, and a concurrent retry waits for the first attempt to finish.
 */
class IdempotencyStore(
    private val jdbc: JdbcOperations,
) {
    fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> String,
    ): Outcome<KeyReused, String> =
        earlier(tenant, key, fingerprint)
            ?: Outcome.success(command().also { jdbc.update(COMPLETE, it, tenant.value, key.value) })

    /**
     * Like [once], for a command that can refuse. A refusal changes nothing and
     * is not remembered: the same request may succeed later. [reused] is the
     * answer to a key that was used for a different command.
     */
    fun <E> onceUnlessRefused(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        reused: E,
        command: () -> Outcome<E, String>,
    ): Outcome<E, String> =
        when (val earlier = earlier(tenant, key, fingerprint)) {
            is Outcome.Success -> {
                earlier
            }

            is Outcome.Failure -> {
                Outcome.failure(reused)
            }

            null -> {
                command().also {
                    when (it) {
                        is Outcome.Success -> jdbc.update(COMPLETE, it.value, tenant.value, key.value)
                        is Outcome.Failure -> jdbc.update(RELEASE, tenant.value, key.value)
                    }
                }
            }
        }

    /** What came of an earlier use of the key; null if there was none, and the key is claimed now. */
    private fun earlier(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
    ): Outcome<KeyReused, String>? {
        jdbc.update(PURGE, tenant.value)
        if (jdbc.update(CLAIM, tenant.value, key.value, fingerprint.value) == 1) return null
        val first = jdbc.queryForMap(FIND, tenant.value, key.value)
        return if (first["fingerprint"] == fingerprint.value) {
            Outcome.success(first["result"].toString())
        } else {
            Outcome.failure(KeyReused)
        }
    }

    private companion object {
        // Clients retry within minutes; a week is generous and keeps the table small.
        const val PURGE = "DELETE FROM idempotency_key WHERE tenant_id = ? AND created_at < now() - interval '7 days'"
        const val CLAIM =
            "INSERT INTO idempotency_key (tenant_id, key, fingerprint, result) VALUES (?, ?, ?, '') " +
                "ON CONFLICT DO NOTHING"
        const val COMPLETE = "UPDATE idempotency_key SET result = ? WHERE tenant_id = ? AND key = ?"
        const val RELEASE = "DELETE FROM idempotency_key WHERE tenant_id = ? AND key = ?"
        const val FIND = "SELECT fingerprint, result FROM idempotency_key WHERE tenant_id = ? AND key = ?"
    }
}
