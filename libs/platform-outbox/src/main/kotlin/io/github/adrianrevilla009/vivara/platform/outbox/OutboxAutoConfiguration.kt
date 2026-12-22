package io.github.adrianrevilla009.vivara.platform.outbox

import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcOperations

@AutoConfiguration(after = [JdbcTemplateAutoConfiguration::class])
class OutboxAutoConfiguration {
    @Bean
    fun outbox(jdbc: JdbcOperations) = Outbox(jdbc)

    @Bean
    fun inbox(jdbc: JdbcOperations) = Inbox(jdbc)
}
