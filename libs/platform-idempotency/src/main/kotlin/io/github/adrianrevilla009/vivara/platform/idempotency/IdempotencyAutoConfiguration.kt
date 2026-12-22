package io.github.adrianrevilla009.vivara.platform.idempotency

import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcOperations

@AutoConfiguration(after = [JdbcTemplateAutoConfiguration::class])
@ConditionalOnClass(JdbcOperations::class)
class IdempotencyAutoConfiguration {
    @Bean
    fun idempotencyStore(jdbc: JdbcOperations) = IdempotencyStore(jdbc)
}
