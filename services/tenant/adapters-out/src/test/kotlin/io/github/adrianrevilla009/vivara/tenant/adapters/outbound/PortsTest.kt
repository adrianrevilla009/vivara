package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.tenant.application.CommandLog
import io.github.adrianrevilla009.vivara.tenant.application.MemberChange
import io.github.adrianrevilla009.vivara.tenant.application.Secrets
import io.github.adrianrevilla009.vivara.tenant.application.TenantEvents
import io.github.adrianrevilla009.vivara.tenant.application.Trail
import io.github.adrianrevilla009.vivara.tenant.application.Work
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Language
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.MemberId
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.TenantName
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.TenantType
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Instant
import java.time.ZoneId

@SpringBootTest(
    classes = [PortsTest.App::class],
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
class PortsTest
    @Autowired
    constructor(
        private val work: Work,
        private val events: TenantEvents,
        private val trail: Trail,
        private val log: CommandLog,
        private val secrets: Secrets,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @ComponentScan
        class App

        private val now = Instant.parse("2026-01-01T10:00:00.123Z")
        private val a = tenant("Gym A")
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

        private fun email(text: String) = EmailAddress.of(text).shouldNotBeNull()

        @Test
        fun `events and audit entries are written with the change`() {
            work.inTenant(a.id) {
                events.created(a)
                events.statusChanged(a)
                events.entitlementsChanged(a)
                events.entitlementsChanged(a.copy(plan = Plan.UNLIMITED))
                events.memberChanged(member(a), MemberChange.JOINED)
                trail.record(a.id, operator, "tenant.created", "tenant" to "${a.id}", mapOf("plan" to "STARTER"))
                trail.looked(a.id, operator, "tenant.listed", "platform" to "tenants")
            }
        }

        @Test
        fun `a command runs once, and secrets do not repeat`() {
            val (key, print) = IdempotencyKey("a-valid-key") to Fingerprint.of(operator, "x")
            work.inTenant(a.id) { log.once(a.id, key, print) { Outcome.success("first") } }

            work.inTenant(a.id) { log.once(a.id, key, print) { Outcome.success("second") } } shouldBe
                Outcome.success("first")
            List(50) { secrets.next() }.toSet().size shouldBe 50
            secrets.next().length shouldBe 43
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
