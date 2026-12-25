package io.github.adrianrevilla009.vivara.reference.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.time.Instant
import java.util.UUID

@JvmInline
value class ItemId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): ItemId = ItemId(parseUuid(text))
    }
}

/**
 * A name of 1 to [MAX_LENGTH] characters, without surrounding spaces or control
 * characters. Counts code points, as the contract and PostgreSQL do.
 */
@JvmInline
value class ItemName private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        const val MAX_LENGTH = 120

        fun of(text: String): Outcome<InvalidItemName, ItemName> {
            val name = text.trim()
            // The contract speaks of the text as sent, which can have more characters than the trimmed one.
            return when {
                text.any(Char::isISOControl) -> Outcome.failure(InvalidItemName.CONTROL_CHARACTER)
                name.isEmpty() -> Outcome.failure(InvalidItemName.BLANK)
                text.codePointCount(0, text.length) > MAX_LENGTH -> Outcome.failure(InvalidItemName.TOO_LONG)
                else -> Outcome.success(ItemName(name))
            }
        }
    }
}

enum class InvalidItemName { BLANK, TOO_LONG, CONTROL_CHARACTER }

/** The sample aggregate: small on purpose, it shows the path every aggregate takes. */
data class Item(
    val id: ItemId,
    val tenantId: TenantId,
    val name: ItemName,
    val registeredAt: Instant,
) {
    /** The fact other parts of the system learn about. */
    fun registered() = ItemRegistered(id, tenantId, name, registeredAt)
}

data class ItemRegistered(
    val itemId: ItemId,
    val tenantId: TenantId,
    val name: ItemName,
    val registeredAt: Instant,
)
