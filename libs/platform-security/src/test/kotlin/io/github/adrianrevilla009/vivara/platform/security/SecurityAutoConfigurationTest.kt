package io.github.adrianrevilla009.vivara.platform.security

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.slf4j.MDC
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.ResponseEntity
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.AuthenticationServiceException
import org.springframework.security.core.AuthenticationException
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.time.Duration

@SpringBootTest(classes = [SecurityAutoConfigurationTest.App::class, SecurityAutoConfigurationTest.Errors::class])
@AutoConfigureMockMvc
class SecurityAutoConfigurationTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
    ) {
        @EnableAutoConfiguration
        @RestController
        class App {
            @GetMapping("/whoami")
            fun whoami(context: RequestContext): String {
                val user = context.actor as Actor.User
                return "${context.tenantId} ${user.id} ${MDC.get("tenant_id")}"
            }

            @GetMapping("/invoices")
            fun invoices(context: RequestContext) = context.require(Permission("invoices:read")).let { "invoices" }

            @OpenToKeys
            @GetMapping("/classes")
            fun classes(context: RequestContext) = "${context.actor}"

            @OpenToKeys
            @GetMapping("/profile")
            fun profile(person: SignedInPerson) = "${person.id}"

            @GetMapping("/me")
            fun me(person: SignedInPerson) = "${person.id} ${person.email} ${person.emailVerified} ${person.name}"

            @GetMapping("/v1/root/whoami")
            fun operator(operator: Actor.Operator) = "${operator.id}"

            @GetMapping("/v1/root/mistake")
            fun mistake(context: RequestContext) = "$context"

            @GetMapping("/mistake")
            fun mistake(operator: Actor.Operator) = "$operator"

            @GetMapping("/actuator/health/liveness")
            fun health(): ResponseEntity<Unit> = ResponseEntity.ok().build()
        }

        @RestControllerAdvice
        class Errors {
            // Stands in for platform-errors, which this library must not know.
            @ExceptionHandler
            fun denied(failure: AccessDeniedException): ResponseEntity<String> =
                ResponseEntity.status(403).body(failure.message)

            @ExceptionHandler
            fun unauthenticated(failure: AuthenticationException): ResponseEntity<String> =
                ResponseEntity.status(if (failure is AuthenticationServiceException) 503 else 401).body("handled")
        }

        private fun call(
            token: String?,
            path: String = "/whoami",
        ) = mvc
            .perform(
                get(path).apply { token?.let { header("Authorization", "Bearer $it") } },
            ).andReturn()
            .response

        @Test
        fun `a valid token becomes the request context and reaches the log context`() {
            val response = call(issuer.token(TENANT, USER))

            response.status shouldBe 200
            response.contentAsString shouldBe "$TENANT $USER $TENANT"
            MDC.get("tenant_id") shouldBe null
        }

        @Test
        fun `requests without a token are refused, health probes are not`() {
            call(null).status shouldBe 401
            call(null).getHeader("WWW-Authenticate") shouldBe "Bearer"
            mvc
                .perform(get("/actuator/health/liveness"))
                .andReturn()
                .response.status shouldBe 200
        }

        @Test
        fun `expired, foreign and misdirected tokens are refused`() {
            call(issuer.token(TENANT, USER, validFor = Duration.ofMinutes(-10))).status shouldBe 401
            call(issuer.token(TENANT, USER, audience = "someone-else")).status shouldBe 401
            call(issuer.token(TENANT, USER, issuer = "https://evil.example")).status shouldBe 401
            TestTokenIssuer().use { other ->
                call(other.token(TENANT, USER, issuer = issuer.issuer)).status shouldBe 401
            }
            call("not-a-token").getHeader("WWW-Authenticate") shouldBe "Bearer error=\"invalid_token\""
        }

        @ParameterizedTest
        @ValueSource(strings = ["", "not-a-uuid", "00000000-0000-0000-0000-000000000000"])
        fun `a token without a usable tenant is forbidden`(tenant: String) {
            call(issuer.token(tenant.ifEmpty { null }, USER)).status shouldBe 403
        }

        @Test
        fun `a token whose user is not a uuid is forbidden`() {
            call(issuer.token(TENANT, "root")).status shouldBe 403
        }

        @Test
        fun `a permission must be in the token`() {
            fun with(vararg permissions: String) =
                call(issuer.token(TENANT, USER, extra = mapOf("perms" to permissions.toList())), "/invoices").status

            with("invoices:read", "members:read") shouldBe 200
            with("invoices:write") shouldBe 403
            with("nonsense") shouldBe 403
            call(issuer.token(TENANT, USER), "/invoices").status shouldBe 403
        }

        @Test
        fun `a key of a tenant opens only what is open to keys, and only in its tenant`() {
            fun with(
                path: String,
                keyOf: Any = TENANT,
                id: String = KEY,
            ) = call(issuer.token(TENANT, USER, extra = mapOf("key_of" to keyOf, "key_id" to id)), path)

            with("/classes").contentAsString shouldBe "Key(id=$KEY)"
            with("/classes", id = "").status shouldBe 403
            with("/whoami").status shouldBe 403
            with("/me").status shouldBe 403
            with("/profile").status shouldBe 403
            with("/classes", keyOf = "0193e0a0-0000-7000-8000-000000000002").status shouldBe 403
            with("/whoami", keyOf = "").status shouldBe 403
            call(issuer.token(TENANT, USER), "/classes").contentAsString shouldBe "User(id=$USER)"
        }

        @Test
        fun `a person without a tenant is known by their token`() {
            val claims = mapOf("email" to "ana@example.com", "email_verified" to true, "name" to "Ana")

            call(issuer.token(null, USER, extra = claims), "/me").contentAsString shouldBe
                "$USER ana@example.com true Ana"
            call(issuer.token(null, USER), "/me").contentAsString shouldBe "$USER null false null"
            call(issuer.token(null, "nobody"), "/me").status shouldBe 403
        }

        @Test
        fun `operator paths take operator tokens only, and nothing else takes those`() {
            call(root.token(null, USER), "/v1/root/whoami").contentAsString shouldBe USER
            call(root.token(null, "nobody"), "/v1/root/whoami").status shouldBe 403
            call(root.token(null, USER, audience = "someone-else"), "/v1/root/whoami").status shouldBe 401
            call(null, "/v1/root/whoami").status shouldBe 401
            call(issuer.token(TENANT, USER), "/v1/root/whoami").status shouldBe 401
            call(root.token(TENANT, USER)).status shouldBe 401
        }

        @Test
        fun `an endpoint on the wrong side refuses everybody`() {
            call(root.token(TENANT, USER), "/v1/root/mistake").status shouldBe 403
            call(issuer.token(TENANT, USER), "/mistake").status shouldBe 403
        }

        companion object {
            private const val TENANT = "0193e0a0-0000-7000-8000-000000000001"
            private const val USER = "0193e0a0-0000-7000-8000-0000000000aa"
            private const val KEY = "0193e0a0-0000-7000-8000-0000000000ff"
            private val issuer = TestTokenIssuer()
            private val root = TestTokenIssuer("https://auth.test/realms/root")

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                listOf(issuer::register, root::registerRoot).forEach { it { name, value -> registry.add(name, value) } }
        }
    }
