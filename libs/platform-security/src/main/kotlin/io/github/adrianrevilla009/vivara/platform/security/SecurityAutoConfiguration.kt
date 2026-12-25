package io.github.adrianrevilla009.vivara.platform.security

import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.web.OAuth2ResourceServerWebSecurityAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.core.annotation.Order
import org.springframework.core.convert.converter.Converter
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.config.ObjectPostProcessor
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configurers.oauth2.server.resource.OAuth2ResourceServerConfigurer
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.HandlerExceptionResolver
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/** Ant patterns that need no token; everything else does. */
@ConfigurationProperties("vivara.security")
data class SecurityProperties(
    val publicPaths: List<String> = listOf("/actuator/health/**"),
    val root: OperatorIssuer? = null,
)

/** Where operators sign in: another realm than customers. The audiences are the same. */
data class OperatorIssuer(
    val issuerUri: String,
    val jwkSetUri: String,
)

/**
 * Every request needs a valid bearer token. Issuer, audience and key location
 * are Spring's `spring.security.oauth2.resourceserver.jwt` properties.
 * Paths under `/v1/root/` accept tokens of the operator issuer only, and nobody
 * when none is configured. Failures go to the MVC exception handlers, so they look like any other error.
 */
@AutoConfiguration(
    before = [OAuth2ResourceServerWebSecurityAutoConfiguration::class, ServletWebSecurityAutoConfiguration::class],
)
@EnableConfigurationProperties(SecurityProperties::class, OAuth2ResourceServerProperties::class)
class SecurityAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean
    fun securityFilterChain(
        http: HttpSecurity,
        properties: SecurityProperties,
        resourceServer: OAuth2ResourceServerProperties,
        @Qualifier("handlerExceptionResolver") errors: HandlerExceptionResolver,
    ): SecurityFilterChain {
        // Spring skips the checks that are not configured, which would accept tokens meant for others.
        check(!resourceServer.jwt.issuerUri.isNullOrBlank()) { "The token issuer (issuer-uri) must be set" }
        check(resourceServer.jwt.audiences.any { it.isNotBlank() }) { "The token audiences must be set" }
        return http
            .bearerTokensOnly(SecurityFailures(errors)) { }
            .authorizeHttpRequests {
                // Reached only when no operator issuer is configured.
                it.requestMatchers(ROOT_PATHS).denyAll()
                properties.publicPaths.forEach { path -> it.requestMatchers(path).permitAll() }
                it.anyRequest().authenticated()
            }.addFilterAfter(TenantLoggingFilter(), BearerTokenAuthenticationFilter::class.java)
            .build()
    }

    @Bean
    @Order(OPERATOR_CHAIN_ORDER)
    @ConditionalOnProperty("vivara.security.root.issuer-uri")
    fun operatorFilterChain(
        http: HttpSecurity,
        properties: SecurityProperties,
        resourceServer: OAuth2ResourceServerProperties,
        @Qualifier("handlerExceptionResolver") errors: HandlerExceptionResolver,
    ): SecurityFilterChain {
        val root = checkNotNull(properties.root)
        check(root.issuerUri != resourceServer.jwt.issuerUri) { "Operators need an issuer of their own" }
        val decoder = NimbusJwtDecoder.withJwkSetUri(root.jwkSetUri).build()
        decoder.setJwtValidator(
            JwtValidators.createDefaultWithValidators(
                JwtIssuerValidator(root.issuerUri),
                { token: Jwt ->
                    val known = token.audience.orEmpty().any { it in resourceServer.jwt.audiences }
                    if (known) {
                        OAuth2TokenValidatorResult.success()
                    } else {
                        OAuth2TokenValidatorResult.failure(
                            WRONG_AUDIENCE,
                        )
                    }
                },
            ),
        )
        val asOperator =
            Converter<Jwt, AbstractAuthenticationToken> {
                JwtAuthenticationToken(it, listOf(SimpleGrantedAuthority(RequestContextResolver.OPERATOR_AUTHORITY)))
            }
        return http
            .securityMatcher(ROOT_PATHS)
            .bearerTokensOnly(SecurityFailures(errors)) { it.decoder(decoder).jwtAuthenticationConverter(asOperator) }
            .authorizeHttpRequests { it.anyRequest().hasAuthority(RequestContextResolver.OPERATOR_AUTHORITY) }
            .build()
    }

    private fun HttpSecurity.bearerTokensOnly(
        failures: SecurityFailures,
        jwt: (OAuth2ResourceServerConfigurer<HttpSecurity>.JwtConfigurer) -> Unit,
    ): HttpSecurity =
        csrf { it.disable() } // no cookies: the token travels in a header
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .exceptionHandling {
                it.authenticationEntryPoint(failures::noToken)
                it.accessDeniedHandler(failures::denied)
            }.oauth2ResourceServer {
                it.jwt(jwt)
                it.authenticationEntryPoint(failures::badToken)
                it.withObjectPostProcessor(answerWhenKeysAreUnavailable(failures))
            }

    @Bean
    fun requestContextConfigurer() =
        object : WebMvcConfigurer {
            override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
                resolvers.add(RequestContextResolver())
            }

            override fun addInterceptors(registry: InterceptorRegistry) {
                registry.addInterceptor(KeyInterceptor())
            }
        }

    /** By default the filter rethrows when the signing keys cannot be fetched, which skips the error handlers. */
    private fun answerWhenKeysAreUnavailable(failures: SecurityFailures) =
        object : ObjectPostProcessor<BearerTokenAuthenticationFilter> {
            override fun <O : BearerTokenAuthenticationFilter> postProcess(filter: O): O =
                filter.apply { setAuthenticationFailureHandler(failures::badToken) }
        }

    private companion object {
        const val ROOT_PATHS = "/v1/root/**"
        const val OPERATOR_CHAIN_ORDER = 1
        val WRONG_AUDIENCE = OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "The token is for another audience", null)
    }
}
