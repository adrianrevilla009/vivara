package io.github.adrianrevilla009.vivara.platform.testing.security

import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.sun.net.httpserver.HttpServer
import io.github.adrianrevilla009.vivara.platform.testing.containers.PropertySink
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.Duration
import java.time.Instant

/** A tiny identity provider: signs tokens and publishes its key over HTTP. */
class TestTokenIssuer(
    val issuer: String = "https://auth.test/realms/vivara",
) : AutoCloseable {
    private val key: RSAKey = RSAKeyGenerator(KEY_BITS).keyID("test").generate()
    private val encoder = NimbusJwtEncoder(ImmutableJWKSet(JWKSet(key)))
    private val server =
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/jwks") { exchange ->
                val body = JWKSet(key.toPublicJWK()).toString().toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(OK, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }

    /** Points Spring's resource server at this issuer. */
    fun register(add: PropertySink) {
        val jwt = "spring.security.oauth2.resourceserver.jwt"
        add("$jwt.issuer-uri") { issuer }
        add("$jwt.jwk-set-uri") { "http://127.0.0.1:${server.address.port}/jwks" }
        add("$jwt.audiences") { AUDIENCE }
    }

    /** A signed token; the defaults are valid, each argument can break one thing. */
    fun token(
        tenant: String?,
        subject: String,
        validFor: Duration = DEFAULT_VALIDITY,
        audience: String = AUDIENCE,
        issuer: String = this.issuer,
    ): String {
        val expires = Instant.now().plus(validFor)
        val claims =
            JwtClaimsSet
                .builder()
                .issuer(issuer)
                .subject(subject)
                .audience(listOf(audience))
                .issuedAt(expires.minus(Duration.ofHours(1)))
                .expiresAt(expires)
        tenant?.let { claims.claim("tid", it) }
        return encoder.encode(JwtEncoderParameters.from(claims.build())).tokenValue
    }

    override fun close() = server.stop(0)

    companion object {
        const val AUDIENCE = "vivara-api"
        private val DEFAULT_VALIDITY = Duration.ofMinutes(5)
        private const val KEY_BITS = 2048
        private const val OK = 200
    }
}
