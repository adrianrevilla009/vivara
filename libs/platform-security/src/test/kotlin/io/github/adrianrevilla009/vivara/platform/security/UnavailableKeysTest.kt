package io.github.adrianrevilla009.vivara.platform.security

import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

@SpringBootTest(
    classes = [SecurityAutoConfigurationTest.App::class],
    properties = [
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:1/jwks",
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://auth.test/realms/vivara",
        "spring.security.oauth2.resourceserver.jwt.audiences=vivara-api",
    ],
)
@AutoConfigureMockMvc
class UnavailableKeysTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
    ) {
        @Test
        fun `when the signing keys cannot be fetched the answer is 503 even if no handler renders it`() {
            val token = TestTokenIssuer().use { it.token("0193e0a0-0000-7000-8000-000000000001", "x") }

            mvc
                .perform(get("/whoami").header("Authorization", "Bearer $token"))
                .andReturn()
                .response.status shouldBe 503
        }
    }
