package io.github.adrianrevilla009.vivara.audit.adapters.inbound

import io.github.adrianrevilla009.vivara.audit.application.AuditLog
import io.github.adrianrevilla009.vivara.audit.domain.ActorType
import io.github.adrianrevilla009.vivara.audit.domain.AuditEntry
import io.github.adrianrevilla009.vivara.audit.domain.Category
import io.github.adrianrevilla009.vivara.audit.domain.EntryId
import io.github.adrianrevilla009.vivara.audit.domain.RecordedActor
import io.github.adrianrevilla009.vivara.audit.domain.Target
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import java.time.Instant

@SpringBootTest(classes = [AuditControllerTest.App::class])
@AutoConfigureMockMvc
class AuditControllerTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val log: AuditLog,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(AuditController::class)
        class App {
            @Bean
            fun log() = mockk<AuditLog>()
        }

        private val tenant = TenantId.new()
        private val user = ActorId.new()
        private val auditor = issuer.token("$tenant", "$user", mapOf("perms" to listOf("audit:read")))
        private val operator = root.token(null, "$user")

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun call(
            path: String,
            token: String?,
        ): MockHttpServletResponse =
            mvc
                .perform(get(path).apply { token?.let { header("Authorization", "Bearer $it") } })
                .andReturn()
                .response

        @Test
        fun `a page shows its entries and where the next one starts`() {
            val id = EntryId(UuidV7.generate())
            val entry =
                AuditEntry(
                    id,
                    tenant,
                    Category.CHANGE,
                    RecordedActor(ActorType.USER, "u-1"),
                    "member.removed",
                    Target("member", "m-1"),
                    mapOf("role" to "coach"),
                    Instant.parse("2026-01-01T10:00:00.123Z"),
                )
            every { log.read(tenant, id, PageSize(1)) } returns Page(listOf(entry), Cursor("$id"))

            call("/v1/entries?cursor=$id&limit=1", auditor).contentAsString shouldBe
                """{"items":[{"id":"$id","occurredAt":"2026-01-01T10:00:00.123Z","category":"CHANGE",""" +
                """"actor":{"type":"USER","id":"u-1"},"action":"member.removed",""" +
                """"target":{"type":"member","id":"m-1"},"details":{"role":"coach"}}],"next":"$id"}"""
        }

        @Test
        fun `reading needs the permission, and operators need their own login`() {
            call("/v1/entries", null).status shouldBe 401
            call("/v1/entries", issuer.token("$tenant", "$user")).status shouldBe 403
            call("/v1/entries", operator).status shouldBe 401
            call("/v1/root/entries?tenant=$tenant", auditor).status shouldBe 401
        }

        @Test
        fun `operators name a tenant or read what belongs to none`() {
            val who = Actor.Operator(user)
            every { log.readAsOperator(who, any(), null, PageSize.DEFAULT) } returns Page(emptyList(), null)

            call("/v1/root/entries?tenant=$tenant", operator).contentAsString shouldBe """{"items":[],"next":null}"""
            call("/v1/root/entries", operator).status shouldBe 200

            verify {
                log.readAsOperator(who, tenant, null, PageSize.DEFAULT)
                log.readAsOperator(who, TenantId.PLATFORM, null, PageSize.DEFAULT)
            }
        }

        @ParameterizedTest
        @ValueSource(strings = ["entries?cursor=7", "entries?limit=0", "entries?limit=201", "entries?limit=x"])
        fun `malformed parameters are 400 problems`(query: String) {
            call("/v1/$query", auditor).contentAsString shouldContain "platform.invalid-request"
            call("/v1/root/entries?tenant=7", operator).status shouldBe 400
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
