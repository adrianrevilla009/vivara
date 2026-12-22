package io.github.adrianrevilla009.vivara.platform.persistence

import com.zaxxer.hikari.HikariDataSource
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.transaction.support.TransactionOperations

/**
 * PostgreSQL puts whole rows into the detail of constraint errors. The driver
 * must leave it out, or personal data would reach the logs.
 */
class HideRowsInErrors : BeanPostProcessor {
    override fun postProcessBeforeInitialization(
        bean: Any,
        beanName: String,
    ): Any = bean.also { if (it is HikariDataSource) it.addDataSourceProperty("logServerErrorDetail", "false") }
}

@AutoConfiguration(after = [JdbcTemplateAutoConfiguration::class, TransactionAutoConfiguration::class])
class PersistenceAutoConfiguration {
    companion object {
        // Static, so it exists before the data source.
        @Bean
        @JvmStatic
        fun hideRowsInErrors() = HideRowsInErrors()
    }

    @Bean
    fun tenantTransaction(
        transactions: TransactionOperations,
        jdbc: JdbcOperations,
    ) = TenantTransaction(transactions, jdbc)
}
