package io.github.adrianrevilla009.vivara.platform.errors.spring

import io.github.adrianrevilla009.vivara.platform.errors.ProblemMapper
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.DispatcherServlet
import java.net.URI

/** Where problem types are documented; each error code is appended to it. */
@ConfigurationProperties("vivara.errors")
data class ProblemProperties(
    val typeBase: URI = URI("https://github.com/adrianrevilla009/vivara/problems/"),
)

@AutoConfiguration
@ConditionalOnClass(DispatcherServlet::class)
@EnableConfigurationProperties(ProblemProperties::class)
class ProblemAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean
    fun problemMapper(properties: ProblemProperties) = ProblemMapper(properties.typeBase)

    @Bean
    fun webExceptionTranslator() = WebExceptionTranslator()

    @Bean
    fun problemExceptionHandler(
        mapper: ProblemMapper,
        translators: ObjectProvider<ExceptionTranslator>,
    ) = ProblemExceptionHandler(mapper, translators.orderedStream().toList())

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = ["org.springframework.security.core.AuthenticationException"])
    class SecurityTranslation {
        @Bean
        fun securityExceptionTranslator() = SecurityExceptionTranslator()
    }
}
