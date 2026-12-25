package io.github.adrianrevilla009.vivara.integration.domain

import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import java.time.Instant
import java.util.UUID

@JvmInline
value class ApiKeyId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()
}

/** What an administrator calls a key, so that they know later which tool has it. */
@JvmInline
value class KeyName(
    val value: String,
) {
    init {
        require(
            value.isNotBlank() && value.length <= MAX_LENGTH && value.none(Char::isISOControl),
        ) { "No name for a key" }
    }

    override fun toString(): String = value

    companion object {
        const val MAX_LENGTH = 80
    }
}

/** What a key can be allowed. Nothing here opens what belongs to one person, such as a diary or a chat. */
enum class Grant(
    val permission: Permission,
) {
    MEMBERS_READ(Permission("members:read")),
    CLASSES_MANAGE(Permission("classes:manage")),
    BOOKINGS_MANAGE(Permission("bookings:manage")),
    CREDITS_MANAGE(Permission("credits:manage")),
}

/** Lets a program act for a tenant. Its secret is not here: only Keycloak knows it. */
data class ApiKey(
    val id: ApiKeyId,
    val name: KeyName,
    val grants: Set<Grant>,
    val createdAt: Instant,
) {
    init {
        require(grants.isNotEmpty()) { "A key without permissions opens nothing" }
    }

    companion object {
        const val MOST = 10
    }
}
