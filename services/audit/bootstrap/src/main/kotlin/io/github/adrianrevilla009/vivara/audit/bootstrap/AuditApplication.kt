package io.github.adrianrevilla009.vivara.audit.bootstrap

import io.github.adrianrevilla009.vivara.audit.adapters.inbound.AuditRecordedListener
import io.github.adrianrevilla009.vivara.audit.application.AuditLog
import io.github.adrianrevilla009.vivara.audit.application.Entries
import io.github.adrianrevilla009.vivara.audit.application.TenantWork
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.audit"])
class AuditApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<AuditApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
class UseCases {
    @Bean
    fun auditLog(
        work: TenantWork,
        entries: Entries,
    ) = AuditLog(work, entries, TimeSource.system())
}

/** The topic every service reports to; it belongs to this service. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun entryTopic() = topic(AuditRecordedListener.TOPIC)

    @Bean
    fun entryDeadLetters() = topic("${AuditRecordedListener.TOPIC}-dlt")

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}
