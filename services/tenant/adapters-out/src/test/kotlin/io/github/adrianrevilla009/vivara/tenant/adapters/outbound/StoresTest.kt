package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.tenant.application.Invitations
import io.github.adrianrevilla009.vivara.tenant.application.MailLimit
import io.github.adrianrevilla009.vivara.tenant.application.MemberFilter
import io.github.adrianrevilla009.vivara.tenant.application.Members
import io.github.adrianrevilla009.vivara.tenant.application.SentMails
import io.github.adrianrevilla009.vivara.tenant.application.Tenants
import io.github.adrianrevilla009.vivara.tenant.application.Usage
import io.github.adrianrevilla009.vivara.tenant.application.Work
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
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CompletableFuture.supplyAsync
import java.util.concurrent.CompletionException
import java.util.concurrent.atomic.AtomicInteger

@SpringBootTest(
    classes = [StoresTest.App::class],
    properties = [
        "spring.flyway.locations=classpath:db/platform,classpath:db/migration",
        "spring.mail.host=localhost",
        "vivara.invitations.from=a@b.test",
        "vivara.accounts.url=http://localhost:1",
        "vivara.accounts.realm=vivara",
        "vivara.accounts.client-id=x",
        "vivara.accounts.client-secret=x",
        "vivara.invitations.accept-url=https://app.test/join",
    ],
)
class StoresTest
    @Autowired
    constructor(
        private val work: Work,
        private val tenants: Tenants,
        private val members: Members,
        private val invitations: Invitations,
        private val mails: SentMails,
        private val jdbc: JdbcTemplate,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @ComponentScan
        class App

        private val now = Instant.parse("2026-01-01T10:00:00.123Z")
        private val a = tenant("Gym A")
        private val b = tenant("Gym B")
        private val ana = ActorId.new()
        private val operator = Actor.Operator(ActorId.new())

        private fun tenant(name: String) =
            Tenant(
                TenantId.new(),
                TenantName.of(name).shouldNotBeNull(),
                TenantType.GYM,
                Plan.STARTER,
                ZoneId.of("Europe/Madrid"),
                Language.SPANISH,
                TenantStatus.ACTIVE,
                now,
            )

        private fun member(
            tenant: Tenant,
            person: ActorId = ActorId.new(),
            role: Role = Role.CLIENT,
        ) = Member(MemberId(UuidV7.generate()), tenant.id, person, email("$person@example.com"), "Ana", role, now)

        private fun invitation(
            tenant: Tenant,
            address: String = "ben@example.com",
        ) = Invitation(
            InvitationId(UuidV7.generate()),
            tenant.id,
            email(address),
            Role.COACH,
            "hash",
            InvitationStatus.PENDING,
            now,
            ana,
        )

        private fun email(text: String) = EmailAddress.of(text).shouldNotBeNull()

        @BeforeEach
        fun bothTenantsExist() = listOf(a, b).forEach { work.inTenant(it.id) { tenants.add(it) } }

        @Test
        fun `everything survives the database, and changes too`() {
            val (member, invitation) = member(a, ana) to invitation(a)
            work.inTenant(a.id) {
                members.add(member)
                invitations.add(invitation)
                tenants.find(a.id) shouldBe a
                members.find(member.id) shouldBe member
                invitations.find(invitation.id) shouldBe invitation

                val changed = a.copy(plan = Plan.GROWTH, status = TenantStatus.SUSPENDED)
                tenants.save(changed)
                members.save(member.copy(role = Role.ADMIN))
                invitations.save(invitation.copy(status = InvitationStatus.ACCEPTED))
                tenants.lock(a.id) shouldBe changed
                members.withEmail(member.email)?.role shouldBe Role.ADMIN
                members.usage() shouldBe Usage(admins = 1, staff = 1, clients = 0)
                invitations.pendingFor(invitation.email) shouldBe null
                invitations.forget(invitation.email)
                invitations.find(invitation.id) shouldBe null

                members.remove(member.id)
                (members.ofPerson(a.id, ana) == null) shouldBe true
            }
        }

        @Test
        fun `a tenant's transaction reaches no row of another tenant, whatever the statement`() {
            val (theirs, invited) = member(b) to invitation(b)
            work.inTenant(b.id) {
                members.add(theirs)
                invitations.add(invited)
            }

            work.inTenant(a.id) {
                tenants.find(b.id) shouldBe null
                tenants.lock(b.id) shouldBe null
                members.find(theirs.id) shouldBe null
                invitations.find(invited.id) shouldBe null
                members.remove(theirs.id)
                for (table in listOf("tenant", "member", "invitation")) {
                    jdbc.queryForList("SELECT 1 FROM $table WHERE tenant_id = '${b.id}'").shouldBeEmpty()
                    jdbc.update("UPDATE $table SET tenant_id = tenant_id WHERE tenant_id = '${b.id}'") shouldBe 0
                    jdbc.update("DELETE FROM $table WHERE tenant_id = '${b.id}'") shouldBe 0
                }
            }
            shouldThrow<DataAccessException> { work.inTenant(a.id) { members.add(member(b)) } }
            shouldThrow<DataAccessException> { work.inTenant(a.id) { invitations.add(invitation(b)) } }
            work.inTenant(b.id) { members.find(theirs.id).shouldNotBeNull() }
        }

        @Test
        fun `without a bound transaction every table is empty`() {
            work.inTenant(a.id) {
                members.add(member(a))
                invitations.add(invitation(a))
            }

            listOf("tenant", "member", "invitation").forEach { jdbc.queryForList("SELECT 1 FROM $it").shouldBeEmpty() }
        }

        @Test
        fun `a person sees their memberships and tenants, nobody else's, and changes none`() {
            val mine = listOf(a, b).map { member(it, ana) }
            mine.forEach { work.inTenant(it.tenantId) { members.add(it) } }
            work.inTenant(a.id) { members.add(member(a)) }

            work.asPerson(ana) {
                members.allOf(ana) shouldContainExactly mine
                jdbc.queryForList("SELECT DISTINCT person_id::text FROM member", String::class.java) shouldBe
                    listOf("$ana")
                tenants.find(a.id) shouldBe a
                jdbc.update("UPDATE member SET role = 'ADMIN'") shouldBe 0
                jdbc.update("UPDATE tenant SET plan = 'UNLIMITED'") shouldBe 0
            }
            work.asPerson(ActorId.new()) { tenants.find(a.id) == null } shouldBe true
        }

        @Test
        fun `an operator pages through all tenants but sees no person`() {
            work.inTenant(a.id) {
                members.add(member(a))
                invitations.add(invitation(a))
            }

            work.asOperator(operator) {
                val newest = tenants.newest(null, PageSize(1)).single()
                (newest.id in listOf(a.id, b.id)) shouldBe true
                tenants.newest(newest.id, PageSize(1)).single().id shouldBe listOf(a.id, b.id).first { it != newest.id }
                listOf("member", "invitation").forEach { jdbc.queryForList("SELECT 1 FROM $it").shouldBeEmpty() }
                jdbc.update("DELETE FROM tenant") shouldBe 0
            }
        }

        @Test
        fun `members come in pages from old to new`() {
            val three = List(3) { member(a) }.sortedBy { "${it.id}" }
            work.inTenant(a.id) {
                three.forEach(members::add)
                members.page(null, PageSize(2)) shouldContainExactly three.take(2)
                members.page(three[1].id, PageSize(2)) shouldContainExactly three.drop(2)
            }
        }

        @Test
        fun `members are found by a part of their name or address, and by person`() {
            val ana = member(a).copy(name = "Ana 100% Pérez", email = email("first@vivara.example"))
            val ben = member(a).copy(name = null, email = email("ben_1@vivara.example"))

            fun found(filter: MemberFilter) = members.page(null, PageSize(5), filter).map { it.id }.toSet()
            work.inTenant(a.id) {
                listOf(ana, ben).forEach(members::add)
                found(MemberFilter("PÉREZ")) shouldBe setOf(ana.id)
                found(MemberFilter("0%")) shouldBe setOf(ana.id)
                found(MemberFilter("n_1@")) shouldBe setOf(ben.id)
                found(MemberFilter("%")) shouldBe setOf(ana.id)
                found(MemberFilter(people = setOf(ben.person, ActorId.new()))) shouldBe setOf(ben.id)
                found(MemberFilter("first", setOf(ben.person))) shouldBe emptySet()
            }
            work.inTenant(b.id) { found(MemberFilter(people = setOf(ben.person))) shouldBe emptySet() }
        }

        @Test
        fun `open invitations come from new to old, and expired ones go`() {
            val three = List(3) { invitation(a, "p$it@example.com") }.sortedByDescending { "${it.id}" }
            val before = now.minusSeconds(1)
            work.inTenant(a.id) {
                three.forEach(invitations::add)
                invitations.countOpen(before) shouldBe 3
                invitations.countOpen(now) shouldBe 0
                invitations.open(before, null, PageSize(2)) shouldContainExactly three.take(2)
                invitations.open(before, three[1].id, PageSize(2)) shouldContainExactly three.drop(2)
                invitations.pendingBy(ana).size shouldBe 3
                invitations.pendingBy(ActorId.new()).shouldBeEmpty()

                invitations.remove(three[0].id)
                invitations.removeExpired(before)
                invitations.countOpen(before) shouldBe 2
                invitations.removeExpired(now)
                invitations.countOpen(before) shouldBe 0
            }
        }

        @Test
        fun `mails are counted for a day, by address and by tenant`() {
            fun sent(
                tenant: Tenant,
                to: String,
                at: Instant = now,
            ) = work.inTenant(tenant.id) { mails.mayLeave(email(to), at, MailLimit(toOneAddress = 2, toAll = 3)) }
            List(3) { sent(a, "p@example.com") } shouldContainExactly listOf(true, true, false)
            List(2) { sent(a, "q@example.com") } shouldContainExactly listOf(true, false)
            sent(b, "p@example.com") shouldBe true
            sent(a, "p@example.com", at = now + Duration.ofDays(1)) shouldBe true
        }

        @Test
        fun `a tenant is created once even when two attempts overlap`() {
            val c = tenant("Gym C")

            fun create() =
                work.inTenant(c.id) {
                    val missing = tenants.lock(c.id) == null
                    if (missing) tenants.add(c)
                    missing
                }

            List(4) { supplyAsync(::create) }.count { it.join() } shouldBe 1
        }

        @Test
        fun `whoever waits too long for a busy tenant is told to come back`() {
            work.inTenant(a.id) {
                tenants.lock(a.id)
                val other = supplyAsync { work.inTenant(a.id) { tenants.lock(a.id).shouldNotBeNull() } }
                val failure = shouldThrow<CompletionException> { other.join() }.cause
                (failure as PlatformException).code shouldBe PlatformErrors.UNAVAILABLE
            }
        }

        @Test
        fun `work for one person alone happens one after another`() {
            val inside = AtomicInteger()

            fun visit() =
                work.asPersonAlone(ana) {
                    val alone = inside.incrementAndGet() == 1
                    Thread.sleep(20)
                    inside.decrementAndGet()
                    alone
                }

            List(4) { supplyAsync(::visit) }.all { it.join() } shouldBe true
        }

        @Test
        fun `only one invitation per address can be open`() {
            work.inTenant(a.id) { invitations.add(invitation(a)) }

            shouldThrow<DataAccessException> { work.inTenant(a.id) { invitations.add(invitation(a)) } }
            work.inTenant(b.id) { invitations.add(invitation(b)) }
        }

        @Test
        fun `changes to one tenant wait for each other, so a limit cannot be overrun`() {
            fun joinIfRoom() =
                work.inTenant(a.id) {
                    tenants.lock(a.id)
                    val room = a.plan.hasRoomFor(Role.COACH, members.usage().staff)
                    if (room) members.add(member(a, role = Role.COACH))
                    room
                }

            val joined = List(8) { supplyAsync(::joinIfRoom) }.map { it.join() }

            joined.count { it } shouldBe a.plan.maxStaff
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
