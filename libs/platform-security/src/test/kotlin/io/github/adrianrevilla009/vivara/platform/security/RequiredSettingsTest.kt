package io.github.adrianrevilla009.vivara.platform.security

import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder

class RequiredSettingsTest {
    private val jwt = "spring.security.oauth2.resourceserver.jwt"

    private fun start(vararg settings: String): String? =
        runCatching {
            SpringApplicationBuilder(SecurityAutoConfigurationTest.App::class.java)
                .web(WebApplicationType.SERVLET)
                .properties("server.port=0", "$jwt.jwk-set-uri=http://127.0.0.1:1/jwks", *settings)
                .run()
                .close()
        }.exceptionOrNull()?.let { failure -> generateSequence(failure) { it.cause }.last().message.orEmpty() }

    @Test
    fun `a service that would skip the issuer or audience check does not start`() {
        start("$jwt.audiences=api").shouldNotBeNull() shouldContain "issuer-uri"
        start("$jwt.issuer-uri=https://a.test").shouldNotBeNull() shouldContain "audiences"
        start("$jwt.issuer-uri=https://a.test", "$jwt.audiences=api") shouldBe null
    }

    @Test
    fun `operators cannot share the issuer of customers`() {
        val root = "vivara.security.root"
        val settings =
            arrayOf("$jwt.issuer-uri=https://a.test", "$jwt.audiences=api", "$root.jwk-set-uri=http://127.0.0.1:1")

        start(*settings, "$root.issuer-uri=https://a.test").shouldNotBeNull() shouldContain "issuer of their own"
        start(*settings, "$root.issuer-uri=https://b.test") shouldBe null
    }
}
