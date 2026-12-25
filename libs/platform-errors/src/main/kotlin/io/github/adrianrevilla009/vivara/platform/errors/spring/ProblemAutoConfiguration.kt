package io.github.adrianrevilla009.vivara.platform.errors.spring

import io.github.adrianrevilla009.vivara.platform.errors.ProblemMapper
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.servlet.DispatcherServlet
import org.springframework.web.servlet.HandlerExceptionResolver
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import tools.jackson.databind.MapperFeature
import tools.jackson.databind.cfg.CoercionAction
import tools.jackson.databind.cfg.CoercionInputShape
import tools.jackson.databind.type.LogicalType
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

    @Bean
    fun singleValues() =
        object : WebMvcConfigurer {
            override fun addInterceptors(registry: InterceptorRegistry) {
                registry.addInterceptor(SingleValues())
            }
        }

    /** A number is not a text and a text is not a number: the contract says which, so the wrong one is a 400. */
    @Bean
    fun strictJsonTypes() =
        JsonMapperBuilderCustomizer { builder ->
            builder.disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            builder.withCoercionConfig(LogicalType.Textual) { text ->
                listOf(CoercionInputShape.Boolean, CoercionInputShape.Integer, CoercionInputShape.Float)
                    .forEach { text.setCoercion(it, CoercionAction.Fail) }
            }
        }

    /** Tests of the adapters start without a web server. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    class Limits {
        @Bean
        fun jsonSize(
            @Qualifier("handlerExceptionResolver") errors: HandlerExceptionResolver,
        ): OncePerRequestFilter = JsonSize(errors)
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = ["org.springframework.security.core.AuthenticationException"])
    class SecurityTranslation {
        @Bean
        fun securityExceptionTranslator() = SecurityExceptionTranslator()
    }
}
