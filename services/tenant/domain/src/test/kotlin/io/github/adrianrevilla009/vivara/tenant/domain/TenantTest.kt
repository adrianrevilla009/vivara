package io.github.adrianrevilla009.vivara.tenant.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration
import java.time.Instant

class TenantTest {
    @Test
    fun `names are trimmed, printable and limited in length`() {
        TenantName.of("  Gimnasio Norte ").toString() shouldBe "Gimnasio Norte"
        TenantName.of("😀".repeat(120)) shouldNotBe null
        listOf("", "  ", "a\u0001", "x".repeat(121)).forEach { TenantName.of(it) shouldBe null }
    }

    @Test
    fun `time zones are places, languages are the ones we speak`() {
        timeZoneOf("Europe/Madrid").toString() shouldBe "Europe/Madrid"
        listOf("", "Mars/Base", "+02:00", "no zone").forEach { timeZoneOf(it) shouldBe null }
        Language.of("es") shouldBe Language.SPANISH
        Language.of("en") shouldBe Language.ENGLISH
        Language.of("fr") shouldBe null
    }

    @ParameterizedTest
    @CsvSource(
        "STARTER, COACH, 2, true",
        "STARTER, ADMIN, 3, false",
        "STARTER, CLIENT, 49, true",
        "STARTER, CLIENT, 50, false",
        "GROWTH, COACH, 3, true",
        "UNLIMITED, CLIENT, 1000000, true",
    )
    fun `a plan limits staff and clients separately`(
        plan: Plan,
        role: Role,
        current: Int,
        fits: Boolean,
    ) {
        plan.hasRoomFor(role, current) shouldBe fits
    }
}

class IdsAndStatesTest {
    @Test
    fun `ids are canonical uuids`() {
        val id = UuidV7.generate()

        MemberId.parse("$id").toString() shouldBe "$id"
        InvitationId.parse("$id").toString() shouldBe "$id"
        shouldThrow<IllegalArgumentException> { MemberId.parse("7") }
    }

    @Test
    fun `suspending keeps everything else as it was`() {
        val name = TenantName.of("Gym").shouldNotBeNull()
        val zone = timeZoneOf("Europe/Madrid").shouldNotBeNull()
        val tenant =
            Tenant(
                TenantId.new(),
                name,
                TenantType.GYM,
                Plan.STARTER,
                zone,
                Language.SPANISH,
                TenantStatus.ACTIVE,
                Instant.EPOCH,
            )

        val suspended = tenant.copy(status = TenantStatus.SUSPENDED)

        tenant.isActive shouldBe true
        suspended.isActive shouldBe false
        suspended.copy(status = TenantStatus.ACTIVE) shouldBe tenant
    }

    @Test
    fun `a member keeps their identity when the role changes`() {
        val email = EmailAddress.of("ana@example.com").shouldNotBeNull()
        val member =
            Member(MemberId(UuidV7.generate()), TenantId.new(), ActorId.new(), email, null, Role.CLIENT, Instant.EPOCH)

        val promoted = member.copy(role = Role.COACH)

        listOf(
            promoted.id,
            promoted.person,
            promoted.tenantId,
            promoted.email,
            promoted.name,
            promoted.joinedAt,
        ) shouldBe
            listOf(member.id, member.person, member.tenantId, member.email, member.name, member.joinedAt)
        refused(Refusal.LAST_ADMIN) shouldBe Outcome.failure(Refusal.LAST_ADMIN)
    }
}

class RoleTest {
    @Test
    fun `only admins hand out rights, and clients see no other people`() {
        Role.entries.filter { Permissions.MEMBERS_MANAGE in it.permissions } shouldBe listOf(Role.ADMIN)
        Role.entries.filter { Permissions.AUDIT_READ in it.permissions } shouldBe listOf(Role.ADMIN)
        Role.entries.filter { Permissions.INTEGRATIONS_MANAGE in it.permissions } shouldBe listOf(Role.ADMIN)
        Role.entries.filter { Permissions.CLASSES_MANAGE in it.permissions } shouldBe
            listOf(Role.ADMIN, Role.FRONT_DESK)
        Role.entries.filter { Permissions.BOOKINGS_MANAGE in it.permissions } shouldBe
            listOf(Role.ADMIN, Role.COACH, Role.INSTRUCTOR, Role.FRONT_DESK)
        Role.entries.filter { Permissions.MEMBERS_READ !in it.permissions } shouldBe listOf(Role.CLIENT)
        Role.entries.filter { !it.isStaff } shouldBe listOf(Role.CLIENT)
        Role.entries.forEach { (Permissions.TENANT_READ in it.permissions) shouldBe true }
    }

    @Test
    fun `inviting staff takes more than inviting a client`() {
        Role.CLIENT.permissionToInvite shouldBe Permissions.MEMBERS_INVITE
        (Role.entries - Role.CLIENT).forEach { it.permissionToInvite shouldBe Permissions.MEMBERS_MANAGE }
        (Permissions.MEMBERS_INVITE in Role.FRONT_DESK.permissions) shouldBe true
    }
}

class EmailAddressTest {
    @Test
    fun `addresses compare without regard to case and spaces`() {
        EmailAddress.of(" Ana.Ruiz+gym@Example.COM ").toString() shouldBe "ana.ruiz+gym@example.com"
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "ana", "ana@", "@example.com", "ana@localhost", "a b@example.com",
            "Ana <ana@example.com>", "a@b.c\nBcc: x@y.z",
        ],
    )
    fun `anything but a plain address is refused`(text: String) {
        EmailAddress.of(text) shouldBe null
    }

    @Test
    fun `an address has at most 254 characters`() {
        val domain = "@" + "d".repeat(60) + ".com"
        EmailAddress.of("a".repeat(64) + domain) shouldNotBe null
        EmailAddress.of("a".repeat(65) + domain) shouldBe null
        EmailAddress.of("a@" + "d".repeat(249) + ".com") shouldBe null
    }
}

class InvitationTest {
    private val now = Instant.parse("2026-12-22T10:00:00Z")
    private val token = InvitationToken(TenantId.new(), InvitationId(UuidV7.generate()), "a-secret")

    private fun invitation(status: InvitationStatus = InvitationStatus.PENDING) =
        Invitation(
            token.invitationId,
            token.tenantId,
            EmailAddress.of("ana@example.com").shouldNotBeNull(),
            Role.CLIENT,
            token.hash(),
            status,
            now + Invitation.VALIDITY,
            invitedBy = null,
        )

    @Test
    fun `an invitation is open for seven days unless used or revoked`() {
        invitation().isOpen(now) shouldBe true
        invitation().isOpen(now + Duration.ofDays(7) - Duration.ofMillis(1)) shouldBe true
        invitation().isOpen(now + Duration.ofDays(7)) shouldBe false
        invitation(InvitationStatus.ACCEPTED).isOpen(now) shouldBe false
        invitation(InvitationStatus.ACCEPTED).isOpen(now) shouldBe false
    }

    @Test
    fun `a token survives the link, and only its own secret opens the invitation`() {
        val read = InvitationToken.parse(token.reveal()).shouldNotBeNull()

        read.tenantId shouldBe token.tenantId
        read.invitationId shouldBe token.invitationId
        invitation().matches(read) shouldBe true
        invitation().matches(InvitationToken(token.tenantId, token.invitationId, "another")) shouldBe false
    }

    @Test
    fun `the secret shows neither in logs nor in the stored hash`() {
        token.toString() shouldNotContain "a-secret"
        token.hash() shouldNotContain "a-secret"
        token.hash().length shouldBe 64
    }

    @Test
    fun `malformed tokens are no tokens`() {
        val (tenant, id) = token.tenantId to token.invitationId
        listOf("", "x", "$tenant.$id", "$tenant.$id.", "$tenant.7.s", "7.$id.s", "$tenant.$id.s.t")
            .forEach { InvitationToken.parse(it) shouldBe null }
    }
}
