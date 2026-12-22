package io.github.adrianrevilla009.vivara.platform.testing.security

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder

class TestTokenIssuerTest {
    @Test
    fun `a token verifies with the published key and carries its claims`() {
        TestTokenIssuer().use { issuer ->
            val properties = mutableMapOf<String, Any>()
            issuer.register { name, value -> properties[name] = value() }
            val jwks = properties["spring.security.oauth2.resourceserver.jwt.jwk-set-uri"].toString()

            val token = NimbusJwtDecoder.withJwkSetUri(jwks).build().decode(issuer.token("t1", "u1"))

            token.subject shouldBe "u1"
            token.getClaimAsString("tid") shouldBe "t1"
            token.audience shouldBe listOf(TestTokenIssuer.AUDIENCE)
        }
    }
}
