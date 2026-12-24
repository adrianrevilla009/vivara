package io.github.adrianrevilla009.vivara.tenant.domain

import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.time.Instant
import java.util.UUID

object Permissions {
    val TENANT_READ = Permission("tenant:read")
    val MEMBERS_READ = Permission("members:read")

    /** Invite clients. */
    val MEMBERS_INVITE = Permission("members:invite")

    /** Invite staff, change roles and remove people. */
    val MEMBERS_MANAGE = Permission("members:manage")
    val AUDIT_READ = Permission("audit:read")

    /** Add foods that everybody in the tenant sees. */
    val FOODS_MANAGE = Permission("foods:manage")

    /** Plan classes and set their rules. */
    val CLASSES_MANAGE = Permission("classes:manage")

    /** See who comes to a class, check people in, add and remove them. */
    val BOOKINGS_MANAGE = Permission("bookings:manage")

    /** Make and end the keys and webhooks with which other tools join in. */
    val INTEGRATIONS_MANAGE = Permission("integrations:manage")

    /** The plan of the tenant, what it sells and what it is paid. */
    val BILLING_MANAGE = Permission("billing:manage")

    /** See the credits of others and give them some. */
    val CREDITS_MANAGE = Permission("credits:manage")

    /** Offer appointments and hold them. */
    val APPOINTMENTS_MANAGE = Permission("appointments:manage")

    /** Decide about messages that members reported. */
    val CHAT_MODERATE = Permission("chat:moderate")

    /** Write programs, give them to people, and publish the workout of the day. */
    val TRAINING_MANAGE = Permission("training:manage")
}

/** What a person is in one tenant. Everything but [CLIENT] is staff. */
enum class Role(
    val permissions: Set<Permission>,
) {
    ADMIN(
        setOf(
            Permissions.TENANT_READ,
            Permissions.MEMBERS_READ,
            Permissions.MEMBERS_INVITE,
            Permissions.MEMBERS_MANAGE,
            Permissions.AUDIT_READ,
            Permissions.FOODS_MANAGE,
            Permissions.CLASSES_MANAGE,
            Permissions.BOOKINGS_MANAGE,
            Permissions.BILLING_MANAGE,
            Permissions.CREDITS_MANAGE,
            Permissions.APPOINTMENTS_MANAGE,
            Permissions.CHAT_MODERATE,
            Permissions.TRAINING_MANAGE,
            Permissions.INTEGRATIONS_MANAGE,
        ),
    ),
    COACH(
        STAFF + Permissions.FOODS_MANAGE + Permissions.BOOKINGS_MANAGE + Permissions.APPOINTMENTS_MANAGE +
            Permissions.TRAINING_MANAGE,
    ),
    NUTRITIONIST(STAFF + Permissions.FOODS_MANAGE + Permissions.APPOINTMENTS_MANAGE),
    INSTRUCTOR(STAFF + Permissions.BOOKINGS_MANAGE + Permissions.TRAINING_MANAGE),
    FRONT_DESK(STAFF + Permissions.CLASSES_MANAGE + Permissions.BOOKINGS_MANAGE + Permissions.CREDITS_MANAGE),
    CLIENT(setOf(Permissions.TENANT_READ)),
    ;

    val isStaff get() = this != CLIENT

    /** Inviting staff hands out rights, so it takes more than inviting a client. */
    val permissionToInvite get() = if (isStaff) Permissions.MEMBERS_MANAGE else Permissions.MEMBERS_INVITE
}

private val STAFF = setOf(Permissions.TENANT_READ, Permissions.MEMBERS_READ, Permissions.MEMBERS_INVITE)

/** Lower-cased, because people type their address in any case and mail servers do not care. */
@JvmInline
value class EmailAddress private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        const val MAX_LENGTH = 254
        private val FORMAT = Regex("^[a-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[a-z0-9-]+(\\.[a-z0-9-]+)+$")

        /** Null when [text] is no plain address; display names and quoted parts are not accepted. */
        fun of(text: String): EmailAddress? {
            val address = text.trim().lowercase()
            return if (address.length <= MAX_LENGTH && FORMAT.matches(address)) EmailAddress(address) else null
        }
    }
}

@JvmInline
value class MemberId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): MemberId = MemberId(parseUuid(text))
    }
}

/** A person's place in a tenant. [email] and [name] are what the person's login said when they joined. */
data class Member(
    val id: MemberId,
    val tenantId: TenantId,
    val person: ActorId,
    val email: EmailAddress,
    val name: String?,
    val role: Role,
    val joinedAt: Instant,
)
