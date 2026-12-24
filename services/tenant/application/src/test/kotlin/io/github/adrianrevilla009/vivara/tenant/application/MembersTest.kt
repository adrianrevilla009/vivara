package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationId
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationToken
import io.github.adrianrevilla009.vivara.tenant.domain.MemberId
import io.github.adrianrevilla009.vivara.tenant.domain.Permissions
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.refused
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Duration

private val done = Outcome.success(Unit)

class InvitationsTest {
    private val world = World()
    private val admin = world.tenantWithAdmin()

    private fun open() =
        world.invite
            .openInvitations(admin, null, PageSize.DEFAULT)
            .getOrNull()
            ?.items
            .orEmpty()

    @Test
    fun `an invited person joins with the role of the invitation`() {
        world.invite(admin, "ana@example.com", Role.COACH)
        open().single().email shouldBe World.email("ana@example.com")

        val ana = world.accept("ana@example.com")

        val overview =
            world.manage
                .overview(ana)
                .getOrNull()
                .shouldNotBeNull()
        overview.me.role shouldBe Role.COACH
        overview.usage shouldBe Usage(admins = 1, staff = 2, clients = 0)
        open().shouldBeEmpty()
        world.events.last() shouldBe "JOINED COACH"
        world.trail.last() shouldBe "User member.joined"
    }

    @Test
    fun `only the invited and verified address opens the door`() {
        world.invite(admin, "ana@example.com", Role.CLIENT)
        val token = world.mails.last()

        world.join.accept(World.person("eve@example.com"), token) shouldBe refused(Refusal.EMAIL_MISMATCH)
        world.join.accept(World.person(null), token) shouldBe refused(Refusal.EMAIL_MISMATCH)
        val guess = InvitationToken(token.tenantId, token.invitationId, "a guess")
        world.join.accept(World.person("ana@example.com"), guess) shouldBe refused(Refusal.INVITATION_INVALID)
        val elsewhere = InvitationToken(TenantId.new(), token.invitationId, "x")
        world.join.accept(World.person("ana@example.com"), elsewhere) shouldBe refused(Refusal.INVITATION_INVALID)
    }

    @Test
    fun `an invitation works once, for one person, for seven days`() {
        world.invite(admin, "ana@example.com", Role.CLIENT)
        val token = world.mails.last()
        val ana = World.person("ana@example.com")

        val joined =
            world.join
                .accept(ana, token)
                .getOrNull()
                .shouldNotBeNull()
        world.join.accept(ana, token).getOrNull() shouldBe joined // a second click
        world.join.accept(World.person("ana@example.com"), token) shouldBe refused(Refusal.INVITATION_INVALID)

        world.invite(admin, "ben@example.com", Role.CLIENT)
        world.time.advance(Duration.ofDays(7))
        open().shouldBeEmpty()
        world.join.accept(World.person("ben@example.com"), world.mails.last()) shouldBe
            refused(Refusal.INVITATION_INVALID)
    }

    @Test
    fun `inviting again replaces the link, revoking ends it`() {
        world.invite(admin, "ana@example.com", Role.CLIENT)
        val old = world.mails.last()
        val id = world.invite(admin, "ana@example.com", Role.CLIENT).getOrNull().shouldNotBeNull()

        open().map { it.id } shouldContainExactly listOf(id)
        world.join.accept(World.person("ana@example.com"), old) shouldBe refused(Refusal.INVITATION_INVALID)

        world.invite.revoke(admin, id) shouldBe done
        world.invite.revoke(admin, id) shouldBe refused(Refusal.NOT_FOUND)
        world.trail.count { it == "User invitation.revoked" } shouldBe 2 // replaced, revoked
        world.join.accept(World.person("ana@example.com"), world.mails.last()) shouldBe
            refused(Refusal.INVITATION_INVALID)
        world.invite.revoke(admin, InvitationId(UuidV7.generate())) shouldBe refused(Refusal.NOT_FOUND)
    }

    @Test
    fun `a retried invitation sends one mail`() {
        val mailsBefore = world.mails.size
        val first = world.invite(admin, "ana@example.com", Role.CLIENT, key = "the-same-key")

        world.invite(admin, "ana@example.com", Role.CLIENT, key = "the-same-key") shouldBe first
        world.invite(admin, "ben@example.com", Role.CLIENT, key = "the-same-key") shouldBe refused(Refusal.KEY_REUSED)
        world.mails.size shouldBe mailsBefore + 1
    }

    @Test
    fun `a retry gets the first answer even when the person has joined since, a refusal can be tried again`() {
        val first = world.invite(admin, "ana@example.com", Role.COACH, key = "the-same-key")
        val ana = world.accept("ana@example.com")
        world.invite(admin, "ana@example.com", Role.COACH, key = "the-same-key") shouldBe first

        world.member(admin, "ben@example.com", Role.COACH)
        world.invite(admin, "cleo@example.com", Role.COACH, key = "another-key") shouldBe refused(Refusal.LIMIT_REACHED)
        world.manage.remove(admin, world.memberId(ana)) shouldBe done
        world.invite(admin, "cleo@example.com", Role.COACH, key = "another-key").getOrNull().shouldNotBeNull()
    }

    @Test
    fun `who may not invite staff cannot replace a staff invitation either`() {
        val desk = world.member(admin, "desk@example.com", Role.FRONT_DESK)
        world.invite(admin, "ana@example.com", Role.COACH)

        world.invite(desk, "ana@example.com", Role.CLIENT) shouldBe refused(Refusal.NOT_ALLOWED)

        world.accept("ana@example.com")
        world.events.last() shouldBe "JOINED COACH"
    }

    @Test
    fun `whoever loses a right loses the invitations sent with it`() {
        val second = world.member(admin, "second@example.com", Role.ADMIN)
        world.invite(second, "backdoor@example.com", Role.ADMIN)
        world.invite(second, "client@example.com", Role.CLIENT)

        world.manage.changeRole(admin, world.memberId(second), Role.COACH) shouldBe done
        open().map { it.email.value } shouldContainExactly listOf("client@example.com")

        world.manage.remove(admin, world.memberId(second)) shouldBe done
        open().shouldBeEmpty()
    }

    @Test
    fun `nobody fills a mailbox by inviting again and again`() {
        fun again() = world.invite(admin, "ana@example.com", Role.CLIENT)
        repeat(Inviter.MAILS_A_DAY.toOneAddress) { again().getOrNull().shouldNotBeNull() }
        again() shouldBe refused(Refusal.TOO_MANY_INVITATIONS)
        world.invite(admin, "ben@example.com", Role.CLIENT).getOrNull().shouldNotBeNull()
        world.time.advance(Duration.ofDays(1))
        again().getOrNull().shouldNotBeNull()
    }

    @Test
    fun `open invitations have a limit and come in pages from new to old`() {
        val ids = List(Invitation.MAX_OPEN) { world.invite(admin, "c$it@example.com", Role.CLIENT).getOrNull() }

        world.invite(admin, "more@example.com", Role.CLIENT) shouldBe refused(Refusal.TOO_MANY_INVITATIONS)
        world.invite(admin, "c0@example.com", Role.CLIENT).getOrNull().shouldNotBeNull() // replaces one
        val first =
            world.invite
                .openInvitations(admin, ids[2], PageSize(1))
                .getOrNull()
                .shouldNotBeNull()
        first.items.single().id shouldBe ids[1]
        first.next?.value shouldBe "${ids[1]}"

        world.time.advance(Invitation.VALIDITY)
        world.invite(admin, "more@example.com", Role.CLIENT).getOrNull().shouldNotBeNull()
    }

    @Test
    fun `members are not invited again and do not join twice`() {
        val ana = ActorId.new()
        world.invite(admin, "ana@example.com", Role.CLIENT)
        world.accept("ana@example.com", ana)

        world.invite(admin, "ana@example.com", Role.COACH) shouldBe refused(Refusal.ALREADY_MEMBER)
        world.invite(admin, "ana.new@example.com", Role.COACH)
        world.join.accept(World.person("ana.new@example.com", ana), world.mails.last()) shouldBe
            refused(Refusal.ALREADY_MEMBER)
    }

    @Test
    fun `the plan's limit holds for invitations that were sent before it was reached`() {
        val people = List(3) { "staff$it@example.com" }
        val tokens = people.map { world.invite(admin, it, Role.COACH).let { world.mails.last() } }

        val answers = people.zip(tokens) { address, token -> world.join.accept(World.person(address), token) }

        answers.filterIsInstance<Outcome.Success<Joined>>() shouldHaveSize 2 // and the admin: three
        answers.last() shouldBe refused(Refusal.LIMIT_REACHED)
        world.invite(admin, "late@example.com", Role.COACH) shouldBe refused(Refusal.LIMIT_REACHED)
        world.invite(admin, "client@example.com", Role.CLIENT).getOrNull().shouldNotBeNull()
    }

    @Test
    fun `nobody joins a suspended tenant`() {
        world.invite(admin, "ana@example.com", Role.CLIENT)
        world.operate.changeStatus(world.operator, admin.tenantId, TenantStatus.SUSPENDED)

        world.join.accept(World.person("ana@example.com"), world.mails.last()) shouldBe
            refused(Refusal.INVITATION_INVALID)
    }
}

class ManageMembersTest {
    private val world = World()
    private val admin = world.tenantWithAdmin(Plan.GROWTH)

    private fun roles() =
        world.manage
            .list(admin, null, PageSize.DEFAULT)
            .getOrNull()
            ?.items
            ?.map { it.role }

    @Test
    fun `members are found by their text and by person`() {
        val ana = world.member(admin, "ana@example.com", Role.CLIENT)
        world.member(admin, "leo@example.com", Role.CLIENT)

        fun found(filter: MemberFilter) =
            world.manage
                .list(admin, null, PageSize.DEFAULT, filter)
                .getOrNull()
                ?.items
                ?.map { it.email.value }

        found(MemberFilter(text = "ANA@")) shouldBe listOf("ana@example.com")
        found(MemberFilter(people = setOf((ana.actor as Actor.User).id))) shouldBe listOf("ana@example.com")
    }

    @ParameterizedTest
    @EnumSource(Role::class)
    fun `rights follow the role`(role: Role) {
        val someone = world.member(admin, "someone@example.com", role)
        val other = world.memberId(world.member(admin, "other@example.com", Role.CLIENT))
        val staffInvitation = world.invite(admin, "coach@example.com", Role.COACH).getOrNull().shouldNotBeNull()

        fun allowed(answer: Outcome<Refusal, Any>) = answer is Outcome.Success

        allowed(world.manage.overview(someone)) shouldBe true
        allowed(world.manage.list(someone, null, PageSize.DEFAULT)) shouldBe role.isStaff
        allowed(world.invite.openInvitations(someone, null, PageSize.DEFAULT)) shouldBe role.isStaff
        allowed(world.invite(someone, "client@example.com", Role.CLIENT)) shouldBe role.isStaff
        allowed(world.invite(someone, "staff@example.com", Role.COACH)) shouldBe (role == Role.ADMIN)
        allowed(world.invite.revoke(someone, staffInvitation)) shouldBe (role == Role.ADMIN)
        allowed(world.manage.changeRole(someone, other, Role.COACH)) shouldBe (role == Role.ADMIN)
        allowed(world.manage.remove(someone, other)) shouldBe (role == Role.ADMIN)
        allowed(world.manage.remove(someone, world.memberId(someone))) shouldBe true
    }

    @Test
    fun `a key reads members when its token says so, and changes nobody`() {
        val key = admin.copy(actor = Actor.Key(ActorId.new()), permissions = setOf(Permissions.MEMBERS_READ))

        fun list(context: RequestContext) = world.manage.list(context, null, PageSize.DEFAULT)

        list(key).getOrNull()?.items.orEmpty() shouldHaveSize 1
        list(key.copy(permissions = emptySet())) shouldBe refused(Refusal.NOT_ALLOWED)
        list(key.copy(tenantId = TenantId.new())) shouldBe refused(Refusal.NOT_ALLOWED)
        val all = key.copy(permissions = Role.ADMIN.permissions)
        world.manage.remove(all, world.memberId(admin)) shouldBe refused(Refusal.NOT_ALLOWED)
        world.manage.overview(all) shouldBe refused(Refusal.NOT_ALLOWED)
    }

    @Test
    fun `another tenant's members do not exist, and strangers get nothing`() {
        val victim = world.memberId(world.member(admin, "ana@example.com", Role.CLIENT))
        val foreign = world.tenantWithAdmin()

        world.manage.remove(foreign, victim) shouldBe refused(Refusal.NOT_FOUND)
        world.manage.changeRole(foreign, victim, Role.COACH) shouldBe refused(Refusal.NOT_FOUND)
        world.manage
            .list(foreign, null, PageSize.DEFAULT)
            .getOrNull()
            ?.items
            .orEmpty() shouldHaveSize 1

        // A token that names a tenant its owner does not belong to.
        val forged = foreign.copy(tenantId = admin.tenantId)
        world.manage.overview(forged) shouldBe refused(Refusal.NOT_ALLOWED)
        world.manage.overview(admin.copy(actor = Actor.System)) shouldBe refused(Refusal.NOT_ALLOWED)
        world.manage.overview(admin.copy(tenantId = TenantId.new())) shouldBe refused(Refusal.NOT_ALLOWED)
    }

    @Test
    fun `a role changes once, and is announced`() {
        val ana = world.memberId(world.member(admin, "ana@example.com", Role.CLIENT))

        repeat(2) { world.manage.changeRole(admin, ana, Role.INSTRUCTOR) shouldBe done }

        roles() shouldBe listOf(Role.ADMIN, Role.INSTRUCTOR)
        world.events.count { it == "ROLE_CHANGED INSTRUCTOR" } shouldBe 1
        world.trail.last() shouldBe "User member.role-changed"
        world.manage.changeRole(admin, MemberId(UuidV7.generate()), Role.COACH) shouldBe refused(Refusal.NOT_FOUND)
    }

    @Test
    fun `promoting a client needs a free staff place, changing between staff roles does not`() {
        val small = world.tenantWithAdmin(Plan.STARTER)
        val coach = world.memberId(world.member(small, "a@example.com", Role.COACH))
        world.member(small, "b@example.com", Role.COACH)
        val client = world.memberId(world.member(small, "c@example.com", Role.CLIENT))

        world.manage.changeRole(small, client, Role.COACH) shouldBe refused(Refusal.LIMIT_REACHED)
        world.manage.changeRole(small, coach, Role.NUTRITIONIST) shouldBe done
    }

    @Test
    fun `the last admin stays until there is another`() {
        val me = world.memberId(admin)
        world.manage.remove(admin, me) shouldBe refused(Refusal.LAST_ADMIN)
        world.manage.changeRole(admin, me, Role.COACH) shouldBe refused(Refusal.LAST_ADMIN)

        world.member(admin, "second@example.com", Role.ADMIN)
        world.manage.remove(admin, me) shouldBe done
        world.trail.last() shouldBe "User member.left"
        world.events.last() shouldBe "REMOVED ADMIN"
        world.manage.overview(admin) shouldBe refused(Refusal.NOT_ALLOWED)
    }

    @Test
    fun `a removed member is out at once and can be invited again`() {
        val ana = world.member(admin, "ana@example.com", Role.CLIENT)

        world.manage.remove(admin, world.memberId(ana)) shouldBe done

        world.trail.last() shouldBe "User member.removed"
        world.manage.overview(ana) shouldBe refused(Refusal.NOT_ALLOWED)
        world.manage.remove(admin, MemberId(UuidV7.generate())) shouldBe refused(Refusal.NOT_FOUND)
        world.member(admin, "ana@example.com", Role.CLIENT)
        roles() shouldBe listOf(Role.ADMIN, Role.CLIENT)
    }

    @Test
    fun `whoever deletes their account leaves, also as the last admin, and takes their invitations along`() {
        val admin = world.tenantWithAdmin()
        world.invite(admin, "leo@example.com", Role.CLIENT)
        val person = (admin.actor as Actor.User).id
        val left = world.events.size

        world.erase.closeAccount(person)
        repeat(2) { world.erase.leave(admin.tenantId, person) }

        world.closed shouldBe listOf(person)
        world.events.drop(left) shouldBe listOf("REMOVED ADMIN")
        world.trail.takeLast(2) shouldBe listOf("System invitation.revoked", "System member.erased")
        world.manage.overview(admin) shouldBe refused(Refusal.NOT_ALLOWED)
    }

    @Test
    fun `the list goes page by page from old to new`() {
        repeat(2) { world.member(admin, "client$it@example.com", Role.CLIENT) }

        val first =
            world.manage
                .list(admin, null, PageSize(2))
                .getOrNull()
                .shouldNotBeNull()
        val next = MemberId.parse(first.next.shouldNotBeNull().value)
        val second =
            world.manage
                .list(admin, next, PageSize(2))
                .getOrNull()
                .shouldNotBeNull()

        (first.items + second.items).map { it.role } shouldBe listOf(Role.ADMIN, Role.CLIENT, Role.CLIENT)
        second.next shouldBe null
    }
}
