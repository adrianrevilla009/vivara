package io.github.adrianrevilla009.vivara.platform.kernel.id

import java.util.UUID

/** The tenant (organization) that owns data. Every table and event carries one. */
@JvmInline
value class TenantId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        /** Owns what belongs to no tenant, such as facts about a person or the platform itself. */
        val PLATFORM = TenantId(UUID(0, 0))

        fun new(ids: UuidV7): TenantId = TenantId(ids.next())

        /** Uses the system clock; inject a [UuidV7] where tests need determinism. */
        fun new(): TenantId = TenantId(UuidV7.generate())

        fun parse(text: String): TenantId = TenantId(parseUuid(text))
    }
}

/** A person who performs an action; services are named by `ServiceName`. */
@JvmInline
value class ActorId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun new(ids: UuidV7): ActorId = ActorId(ids.next())

        /** Uses the system clock; inject a [UuidV7] where tests need determinism. */
        fun new(): ActorId = ActorId(UuidV7.generate())

        fun parse(text: String): ActorId = ActorId(parseUuid(text))
    }
}

/**
 * Parses the canonical 36-character form only; `UUID.fromString` alone also
 * accepts shortened groups such as `1-2-3-4-5`.
 */
fun parseUuid(text: String): UUID {
    require(CANONICAL.matches(text)) { "Not a canonical UUID: '$text'" }
    return UUID.fromString(text)
}

private val CANONICAL = Regex("^[0-9a-fA-F]{8}-([0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}$")
