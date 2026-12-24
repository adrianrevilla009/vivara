package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.github.adrianrevilla009.vivara.tenant.application.ActiveTenant
import io.github.adrianrevilla009.vivara.tenant.application.JoinTenant
import io.github.adrianrevilla009.vivara.tenant.application.Joined
import io.github.adrianrevilla009.vivara.tenant.application.ManageInvitations
import io.github.adrianrevilla009.vivara.tenant.application.ManageMembers
import io.github.adrianrevilla009.vivara.tenant.application.MemberFilter
import io.github.adrianrevilla009.vivara.tenant.application.Membership
import io.github.adrianrevilla009.vivara.tenant.application.OperateTenants
import io.github.adrianrevilla009.vivara.tenant.application.Overview
import io.github.adrianrevilla009.vivara.tenant.application.Person
import io.github.adrianrevilla009.vivara.tenant.application.Usage
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationId
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationStatus
import io.github.adrianrevilla009.vivara.tenant.domain.Language
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.MemberId
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.TenantName
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.TenantType
import io.github.adrianrevilla009.vivara.tenant.domain.refused
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.time.Instant
import java.time.ZoneId

private const val AT = "2026-01-01T10:00:00.123Z"

@SpringBootTest(classes = [ControllersTest.App::class])
@AutoConfigureMockMvc
class ControllersTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val operate: OperateTenants,
        private val manage: ManageMembers,
        private val invite: ManageInvitations,
        private val join: JoinTenant,
        private val active: ActiveTenant,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(
            TenantController::class,
            InvitationController::class,
            RootTenantController::class,
            PersonController::class,
        )
        class App {
            @Bean
            fun operate() = mockk<OperateTenants>()

            @Bean
            fun manage() = mockk<ManageMembers>()

            @Bean
            fun invite() = mockk<ManageInvitations>()

            @Bean
            fun join() = mockk<JoinTenant>()

            @Bean
            fun active() = mockk<ActiveTenant>()
        }

        private val user = ActorId.new()
        private val email = EmailAddress.of("ana@example.com").shouldNotBeNull()
        private val tenant =
            Tenant(
                TenantId.new(),
                TenantName.of("Gym").shouldNotBeNull(),
                TenantType.GYM,
                Plan.STARTER,
                ZoneId.of("Europe/Madrid"),
                Language.SPANISH,
                TenantStatus.ACTIVE,
                Instant.parse(AT),
            )
        private val member =
            Member(MemberId(UuidV7.generate()), tenant.id, user, email, "Ana", Role.COACH, Instant.parse(AT))
        private val invitation =
            Invitation(
                InvitationId(UuidV7.generate()),
                tenant.id,
                email,
                Role.COACH,
                "hash",
                InvitationStatus.PENDING,
                Instant.parse(AT),
                user,
            )
        private val context = RequestContext(tenant.id, Actor.User(user))
        private val operator = Actor.Operator(user)
        private val memberToken = issuer.token("${tenant.id}", "$user")
        private val operatorToken = root.token(null, "$user")

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun call(
            method: String,
            path: String,
            body: String? = null,
            token: String? = if ("/root/" in path) operatorToken else memberToken,
        ): MockHttpServletResponse =
            mvc
                .perform(
                    request(HttpMethod.valueOf(method), path).header("Idempotency-Key", "a-valid-key").apply {
                        token?.let { header("Authorization", "Bearer $it") }
                        body?.let { contentType(MediaType.APPLICATION_JSON).content(it) }
                    },
                ).andReturn()
                .response

        @Test
        fun `the overview shows the tenant, my place in it and what is left of the plan`() {
            every { manage.overview(context) } returns Outcome.success(Overview(tenant, member, Usage(1, 2, 3)))

            call("GET", "/v1/tenant").contentAsString shouldBe
                """{"id":"${tenant.id}","name":"Gym","type":"GYM","plan":"STARTER","timeZone":"Europe/Madrid",""" +
                """"locale":"es","me":{"memberId":"${member.id}","role":"COACH",""" +
                """"permissions":["tenant:read","members:read","members:invite","foods:manage",""" +
                """"bookings:manage","appointments:manage","training:manage"]},""" +
                """"staff":{"used":2,"limit":3},"clients":{"used":3,"limit":50}}"""
        }

        @Test
        fun `members are listed, changed and removed`() {
            val filter = MemberFilter("an", setOf(member.person))
            every { manage.list(context, member.id, PageSize(1), filter) } returns
                Outcome.success(Page(listOf(member), Cursor("${member.id}")))
            every { manage.changeRole(context, member.id, Role.ADMIN) } returns Outcome.success(Unit)
            every { manage.remove(context, member.id) } returns refused(Refusal.LAST_ADMIN)

            call("GET", "/v1/members?cursor=${member.id}&limit=1&q=an&person=${member.person}").contentAsString shouldBe
                """{"items":[{"id":"${member.id}","personId":"${member.person}",""" +
                """"name":"Ana","email":"ana@example.com","role":"COACH",""" +
                """"joinedAt":"$AT"}],"next":"${member.id}"}"""
            call("GET", "/v1/members?q=${"x".repeat(101)}").status shouldBe 400
            call("GET", "/v1/members?person=nobody").status shouldBe 400
            call("PUT", "/v1/members/${member.id}/role", """{"role":"ADMIN"}""").status shouldBe 204
            call("DELETE", "/v1/members/${member.id}").contentAsString shouldContain "tenant.last-admin"
        }

        @Test
        fun `invitations are listed, sent and revoked`() {
            every { invite.openInvitations(context, null, PageSize.DEFAULT) } returns
                Outcome.success(Page(listOf(invitation), null))
            every { invite.invite(context, any(), email, Role.CLIENT) } returns Outcome.success(invitation.id)
            every { invite.revoke(context, invitation.id) } returns Outcome.success(Unit)

            call("GET", "/v1/invitations").contentAsString shouldBe
                """{"items":[{"id":"${invitation.id}","email":"ana@example.com","role":"COACH","expiresAt":"$AT"}],""" +
                """"next":null}"""
            val sent = call("POST", "/v1/invitations", """{"email":"Ana@example.com","role":"CLIENT"}""")
            sent.status shouldBe 201
            sent.getHeader("Location") shouldBe "/v1/invitations/${invitation.id}"
            sent.contentAsString shouldBe """{"id":"${invitation.id}"}"""
            call("DELETE", "/v1/invitations/${invitation.id}").status shouldBe 204
        }

        @Test
        fun `accepting needs no tenant, and only a verified address counts`() {
            every { join.accept(any(), any()) } returns Outcome.success(Joined(tenant, member))
            val body = """{"token":"${tenant.id}.${invitation.id}.secret"}"""
            val claims = mapOf("email" to "Ana@example.com", "name" to "Ana")

            fun accept(verified: Boolean) =
                call(
                    "POST",
                    "/v1/invitations/accept",
                    body,
                    issuer.token(null, "$user", claims + ("email_verified" to verified)),
                )

            accept(verified = true).contentAsString shouldBe
                """{"tenantId":"${tenant.id}","tenantName":"Gym","role":"COACH"}"""
            accept(verified = false)

            verify {
                join.accept(Person(user, email, "Ana"), match { it.invitationId == invitation.id })
                join.accept(Person(user, null, "Ana"), any())
            }
            call("POST", "/v1/invitations/accept", """{"token":"x"}""").status shouldBe 404
        }

        @Test
        fun `a person without a tenant sees their choices and switches`() {
            val nowhere = issuer.token(null, "$user")
            every { active.choices(user) } returns listOf(Membership(tenant, Role.COACH))
            every { active.switch(user, tenant.id) } returns Outcome.success(Unit)

            call("GET", "/v1/me/tenants", token = nowhere).contentAsString shouldBe
                """{"items":[{"id":"${tenant.id}","name":"Gym","type":"GYM","role":"COACH"}]}"""

            fun switch(to: String) = call("PUT", "/v1/me/active-tenant", """{"tenantId":"$to"}""", nowhere).status
            switch("${tenant.id}") shouldBe 204
            switch("home") shouldBe 422
            call("PUT", "/v1/me/active-tenant", "{}", nowhere).status shouldBe 422
        }

        @Test
        fun `operators list, create and change tenants`() {
            every { operate.list(operator, null, PageSize.DEFAULT) } returns Page(listOf(tenant), null)
            every { operate.create(operator, any()) } returns Outcome.success(tenant.id)
            every { operate.changeStatus(operator, tenant.id, TenantStatus.SUSPENDED) } returns Outcome.success(Unit)
            every { operate.changePlan(operator, tenant.id, Plan.GROWTH) } returns refused(Refusal.NOT_FOUND)

            every { operate.inviteAdmin(operator, tenant.id, any(), email) } returns Outcome.success(invitation.id)

            val again =
                call("POST", "/v1/root/tenants/${tenant.id}/admin-invitations", """{"email":"ana@example.com"}""")
            again.status shouldBe 201
            again.contentAsString shouldBe """{"id":"${invitation.id}"}"""
            call("GET", "/v1/root/tenants").contentAsString shouldBe
                """{"items":[{"id":"${tenant.id}","name":"Gym","type":"GYM","plan":"STARTER","status":"ACTIVE",""" +
                """"timeZone":"Europe/Madrid","locale":"es","createdAt":"$AT"}],"next":null}"""
            call("GET", "/v1/root/tenants?cursor=7").status shouldBe 400
            call("POST", "/v1/root/tenants", creation()).status shouldBe 201
            call("PUT", "/v1/root/tenants/${tenant.id}/status", """{"status":"SUSPENDED"}""").status shouldBe 204
            call("PUT", "/v1/root/tenants/${tenant.id}/plan", """{"plan":"GROWTH"}""").status shouldBe 404
            verify {
                operate.create(
                    operator,
                    match { it.name.value == "Gym" && it.adminEmail == email && it.timeZone.id == "Europe/Madrid" },
                )
            }
        }

        private fun creation(vararg changes: Pair<String, String>): String {
            val fields =
                mapOf(
                    "name" to "Gym",
                    "type" to "GYM",
                    "plan" to "STARTER",
                    "timeZone" to "Europe/Madrid",
                    "locale" to "es",
                    "adminEmail" to "ana@example.com",
                ) + changes
            return fields.entries.joinToString(",", "{", "}") { (name, value) -> """"$name":"$value"""" }
        }

        @ParameterizedTest
        @CsvSource("name,' '", "type,BAR", "plan,FREE", "timeZone,Mars", "locale,fr", "adminEmail,ana")
        fun `a bad field is a validation problem that points at it`(
            field: String,
            value: String,
        ) {
            val response = call("POST", "/v1/root/tenants", creation(field to value))

            response.status shouldBe 422
            response.contentAsString shouldContain """"pointer":"/$field""""
        }

        @ParameterizedTest
        @CsvSource(
            "NOT_ALLOWED, 403, platform.forbidden",
            "NOT_FOUND, 404, platform.not-found",
            "KEY_REUSED, 409, platform.idempotency-key-reused",
            "ALREADY_MEMBER, 409, tenant.already-member",
            "LIMIT_REACHED, 409, tenant.limit-reached",
            "HAS_ADMIN, 409, tenant.has-admin",
            "TOO_MANY_INVITATIONS, 409, tenant.too-many-invitations",
            "INVITATION_INVALID, 404, tenant.invitation-invalid",
            "EMAIL_MISMATCH, 403, tenant.email-mismatch",
        )
        fun `every refusal has its own code`(
            reason: Refusal,
            status: Int,
            code: String,
        ) {
            every { manage.overview(any()) } returns refused(reason)

            val response = call("GET", "/v1/tenant")

            response.status shouldBe status
            response.contentAsString shouldContain """"code":"$code""""
        }

        @Test
        fun `customers and operators cannot use each other's side`() {
            call("GET", "/v1/root/tenants", token = memberToken).status shouldBe 401
            call("GET", "/v1/tenant", token = operatorToken).status shouldBe 401
            call("GET", "/v1/tenant", token = null).status shouldBe 401
        }

        companion object {
            private val issuer = TestTokenIssuer()
            private val root = TestTokenIssuer("https://auth.test/realms/root")

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                listOf(issuer::register, root::registerRoot).forEach { it { name, value -> registry.add(name, value) } }
        }
    }
