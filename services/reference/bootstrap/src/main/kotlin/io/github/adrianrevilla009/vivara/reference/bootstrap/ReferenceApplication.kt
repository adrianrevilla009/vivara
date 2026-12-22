package io.github.adrianrevilla009.vivara.reference.bootstrap

import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.reference.adapters.inbound.ItemRegisteredListener
import io.github.adrianrevilla009.vivara.reference.application.CommandLog
import io.github.adrianrevilla009.vivara.reference.application.HandledEvents
import io.github.adrianrevilla009.vivara.reference.application.ItemEvents
import io.github.adrianrevilla009.vivara.reference.application.ItemQueries
import io.github.adrianrevilla009.vivara.reference.application.ItemViews
import io.github.adrianrevilla009.vivara.reference.application.Items
import io.github.adrianrevilla009.vivara.reference.application.ProjectItemHandler
import io.github.adrianrevilla009.vivara.reference.application.RegisterItemHandler
import io.github.adrianrevilla009.vivara.reference.application.TenantWork
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.reference"])
class ReferenceApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<ReferenceApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
class UseCases {
    @Bean
    fun time(): TimeSource = TimeSource.system()

    @Bean
    fun registerItem(
        work: TenantWork,
        log: CommandLog,
        items: Items,
        events: ItemEvents,
        time: TimeSource,
    ) = RegisterItemHandler(work, log, items, events, UuidV7(time), time)

    @Bean
    fun projectItem(
        work: TenantWork,
        handled: HandledEvents,
        views: ItemViews,
    ) = ProjectItemHandler(work, handled, views)

    @Bean
    fun itemQueries(
        work: TenantWork,
        items: Items,
        views: ItemViews,
    ) = ItemQueries(work, items, views)
}

/** Topics this service owns, created at start-up when the broker does not have them. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun itemTopic() = topic(ItemRegisteredListener.TOPIC)

    @Bean
    fun itemDeadLetters() = topic("${ItemRegisteredListener.TOPIC}-dlt")

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}
