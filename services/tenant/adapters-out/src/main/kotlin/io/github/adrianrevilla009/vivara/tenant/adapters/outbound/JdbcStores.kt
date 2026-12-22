package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.tenant.application.Invitations
import io.github.adrianrevilla009.vivara.tenant.application.Members
import io.github.adrianrevilla009.vivara.tenant.application.Tenants
import io.github.adrianrevilla009.vivara.tenant.application.Usage
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationId
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationStatus
import io.github.adrianrevilla009.vivara.tenant.domain.Language
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.MemberId
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.TenantName
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.TenantType
import org.springframework.data.annotation.Id
import org.springframework.data.jdbc.core.JdbcAggregateOperations
import org.springframework.data.relational.core.mapping.Table
import org.springframework.jdbc.UncategorizedSQLException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// Row-level security limits every statement here to what the transaction may see.

@Table("tenant")
data class TenantRow(
    @Id val tenantId: UUID,
    val name: String,
    val type: TenantType,
    val plan: Plan,
    val timeZone: String,
    val language: Language,
    val status: TenantStatus,
    val createdAt: Instant,
)

private fun Tenant.toRow() = TenantRow(id.value, name.value, type, plan, timeZone.id, language, status, createdAt)

private fun TenantRow.toTenant() =
    Tenant(
        id = TenantId(tenantId),
        name = checkNotNull(TenantName.of(name)) { "Tenant $tenantId is stored with an invalid name" },
        type = type,
        plan = plan,
        timeZone = ZoneId.of(timeZone),
        language = language,
        status = status,
        createdAt = createdAt,
    )

@Repository
class JdbcTenants(
    private val rows: JdbcAggregateOperations,
    private val jdbc: JdbcClient,
) : Tenants {
    override fun add(tenant: Tenant) {
        rows.insert(tenant.toRow())
    }

    override fun save(tenant: Tenant) {
        rows.update(tenant.toRow())
    }

    override fun find(id: TenantId): Tenant? = rows.findById(id.value, TenantRow::class.java)?.toTenant()

    override fun lock(id: TenantId): Tenant? {
        // Unlike a row lock this also works before the row exists. Whoever waits
        // holds a connection, so the wait is short and the client tries again.
        jdbc.sql("SET LOCAL lock_timeout = '3s'").update()
        try {
            jdbc
                .sql("SELECT pg_advisory_xact_lock(hashtextextended('tenant:' || ?, 0))")
                .param("$id")
                .query()
                .listOfRows()
        } catch (failure: UncategorizedSQLException) {
            if (failure.sqlException?.sqlState != LOCK_NOT_AVAILABLE) throw failure
            throw PlatformException(PlatformErrors.UNAVAILABLE, "The tenant is busy. Try again later.", cause = failure)
        }
        return find(id)
    }

    // Ids are UUIDv7, so their order is the order of creation.
    override fun newest(
        after: TenantId?,
        limit: PageSize,
    ): List<Tenant> =
        jdbc
            .sql(
                """
                SELECT * FROM tenant WHERE cast(:after AS uuid) IS NULL OR tenant_id < :after
                ORDER BY tenant_id DESC LIMIT :limit
                """.trimIndent(),
            ).param("after", after?.value)
            .param("limit", limit.value)
            .query(TenantRow::class.java)
            .list()
            .mapNotNull { it?.toTenant() }

    private companion object {
        const val LOCK_NOT_AVAILABLE = "55P03"
    }
}

@Table("member")
data class MemberRow(
    @Id val id: UUID,
    val tenantId: UUID,
    val personId: UUID,
    val email: String,
    val name: String?,
    val role: Role,
    val joinedAt: Instant,
)

private fun Member.toRow() = MemberRow(id.value, tenantId.value, person.value, email.value, name, role, joinedAt)

private fun MemberRow.toMember() =
    Member(MemberId(id), TenantId(tenantId), ActorId(personId), storedEmail(email), name, role, joinedAt)

private fun storedEmail(text: String) = checkNotNull(EmailAddress.of(text)) { "A stored email address is not valid" }

@Repository
class JdbcMembers(
    private val rows: JdbcAggregateOperations,
    private val jdbc: JdbcClient,
) : Members {
    override fun add(member: Member) {
        rows.insert(member.toRow())
    }

    override fun save(member: Member) {
        rows.update(member.toRow())
    }

    override fun remove(id: MemberId) = rows.deleteById(id.value, MemberRow::class.java)

    override fun find(id: MemberId): Member? = rows.findById(id.value, MemberRow::class.java)?.toMember()

    override fun ofPerson(
        tenant: TenantId,
        person: ActorId,
    ): Member? =
        select("WHERE tenant_id = :tenant AND person_id = :person", "tenant" to tenant.value, "person" to person.value)
            .singleOrNull()

    override fun withEmail(email: EmailAddress): Member? =
        select("WHERE email = :email LIMIT 1", "email" to email.value).singleOrNull()

    override fun allOf(person: ActorId): List<Member> =
        select("WHERE person_id = :person ORDER BY joined_at", "person" to person.value)

    override fun page(
        after: MemberId?,
        limit: PageSize,
    ): List<Member> =
        select(
            "WHERE cast(:after AS uuid) IS NULL OR id > :after ORDER BY id LIMIT :limit",
            "after" to after?.value,
            "limit" to limit.value,
        )

    override fun usage(): Usage =
        jdbc
            .sql(
                """
                SELECT count(*) FILTER (WHERE role = 'ADMIN') AS admins,
                       count(*) FILTER (WHERE role <> 'CLIENT') AS staff,
                       count(*) FILTER (WHERE role = 'CLIENT') AS clients
                FROM member
                """.trimIndent(),
            ).query { row, _ -> Usage(row.getInt("admins"), row.getInt("staff"), row.getInt("clients")) }
            .single()

    private fun select(
        rest: String,
        vararg parameters: Pair<String, Any?>,
    ): List<Member> =
        jdbc
            .sql("SELECT * FROM member $rest")
            .params(parameters.toMap())
            .query(MemberRow::class.java)
            .list()
            .mapNotNull { it?.toMember() }
}

@Table("invitation")
data class InvitationRow(
    @Id val id: UUID,
    val tenantId: UUID,
    val email: String,
    val role: Role,
    val secretHash: String,
    val status: InvitationStatus,
    val expiresAt: Instant,
    val invitedBy: UUID?,
)

private fun Invitation.toRow() =
    InvitationRow(id.value, tenantId.value, email.value, role, secretHash, status, expiresAt, invitedBy?.value)

private fun InvitationRow.toInvitation() =
    Invitation(
        id = InvitationId(id),
        tenantId = TenantId(tenantId),
        email = storedEmail(email),
        role = role,
        secretHash = secretHash,
        status = status,
        expiresAt = expiresAt,
        invitedBy = invitedBy?.let(::ActorId),
    )

@Repository
class JdbcInvitations(
    private val rows: JdbcAggregateOperations,
    private val jdbc: JdbcClient,
) : Invitations {
    override fun add(invitation: Invitation) {
        rows.insert(invitation.toRow())
    }

    override fun save(invitation: Invitation) {
        rows.update(invitation.toRow())
    }

    override fun find(id: InvitationId): Invitation? =
        rows.findById(id.value, InvitationRow::class.java)?.toInvitation()

    override fun remove(id: InvitationId) = rows.deleteById(id.value, InvitationRow::class.java)

    override fun pendingFor(email: EmailAddress): Invitation? =
        jdbc.invitations("WHERE status = 'PENDING' AND email = :email", "email" to email.value).singleOrNull()

    override fun pendingBy(inviter: ActorId): List<Invitation> =
        jdbc.invitations("WHERE status = 'PENDING' AND invited_by = :inviter", "inviter" to inviter.value)

    override fun open(
        now: Instant,
        after: InvitationId?,
        limit: PageSize,
    ): List<Invitation> =
        jdbc.invitations(
            "WHERE status = 'PENDING' AND expires_at > :now AND (cast(:after AS uuid) IS NULL OR id < :after) " +
                "ORDER BY id DESC LIMIT :limit",
            "now" to Timestamp.from(now),
            "after" to after?.value,
            "limit" to limit.value,
        )

    override fun countOpen(now: Instant): Int =
        jdbc
            .sql("SELECT count(*) FROM invitation WHERE status = 'PENDING' AND expires_at > ?")
            .param(Timestamp.from(now))
            .query(Int::class.java)
            .single()

    override fun forget(email: EmailAddress) {
        jdbc.sql("DELETE FROM invitation WHERE status = 'ACCEPTED' AND email = ?").param(email.value).update()
    }

    override fun removeExpired(now: Instant) {
        jdbc.sql("DELETE FROM invitation WHERE expires_at <= ?").param(Timestamp.from(now)).update()
    }
}

private fun JdbcClient.invitations(
    rest: String,
    vararg parameters: Pair<String, Any?>,
): List<Invitation> =
    sql("SELECT * FROM invitation $rest")
        .params(parameters.toMap())
        .query(InvitationRow::class.java)
        .list()
        .mapNotNull { it?.toInvitation() }
