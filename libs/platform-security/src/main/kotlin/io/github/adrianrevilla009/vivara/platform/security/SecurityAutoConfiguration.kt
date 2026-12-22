package io.github.adrianrevilla009.vivara.platform.security

import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.web.OAuth2ResourceServerWebSecurityAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.security.config.ObjectPostProcessor
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.HandlerExceptionResolver
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/** Ant patterns that need no token; everything else does. */
@ConfigurationProperties("vivara.security")
data class SecurityProperties(
    val publicPaths: List<String> = listOf("/actuator/health/**"),
)

/**
 * Every request needs a valid bearer token. Issuer, audience and key location
 * are Spring's `spring.security.oauth2.resourceserver.jwt` properties.
 * Failures go to the MVC exception handlers, so they look like any other error.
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
        val failures = SecurityFailures(errors)
        return http
            .csrf { it.disable() } // no cookies: the token travels in a header
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                properties.publicPaths.forEach { path -> it.requestMatchers(path).permitAll() }
                it.anyRequest().authenticated()
            }.exceptionHandling {
                it.authenticationEntryPoint(failures::noToken)
                it.accessDeniedHandler(failures::denied)
            }.oauth2ResourceServer {
                it.jwt { }
                it.authenticationEntryPoint(failures::badToken)
                it.withObjectPostProcessor(answerWhenKeysAreUnavailable(failures))
            }.addFilterAfter(TenantLoggingFilter(), BearerTokenAuthenticationFilter::class.java)
            .build()
    }

    @Bean
    fun requestContextConfigurer() =
        object : WebMvcConfigurer {
            override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
                resolvers.add(RequestContextResolver())
            }
        }

    /** By default the filter rethrows when the signing keys cannot be fetched, which skips the error handlers. */
    private fun answerWhenKeysAreUnavailable(failures: SecurityFailures) =
        object : ObjectPostProcessor<BearerTokenAuthenticationFilter> {
            override fun <O : BearerTokenAuthenticationFilter> postProcess(filter: O): O =
                filter.apply { setAuthenticationFailureHandler(failures::badToken) }
        }
}
