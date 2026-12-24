package io.github.adrianrevilla009.vivara.integration.bootstrap

import io.github.adrianrevilla009.vivara.integration.adapters.inbound.NewsListener
import io.github.adrianrevilla009.vivara.integration.adapters.inbound.TenantListener
import io.github.adrianrevilla009.vivara.integration.application.ApiKeys
import io.github.adrianrevilla009.vivara.integration.application.Caller
import io.github.adrianrevilla009.vivara.integration.application.CommandLog
import io.github.adrianrevilla009.vivara.integration.application.Deliveries
import io.github.adrianrevilla009.vivara.integration.application.HandledEvents
import io.github.adrianrevilla009.vivara.integration.application.KeyAccounts
import io.github.adrianrevilla009.vivara.integration.application.ManageKeys
import io.github.adrianrevilla009.vivara.integration.application.ManageWebhooks
import io.github.adrianrevilla009.vivara.integration.application.Outcomes
import io.github.adrianrevilla009.vivara.integration.application.Post
import io.github.adrianrevilla009.vivara.integration.application.Queue
import io.github.adrianrevilla009.vivara.integration.application.Tally
import io.github.adrianrevilla009.vivara.integration.application.TellNews
import io.github.adrianrevilla009.vivara.integration.application.Trail
import io.github.adrianrevilla009.vivara.integration.application.Webhooks
import io.github.adrianrevilla009.vivara.integration.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.integration"])
class IntegrationApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<IntegrationApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
@Suppress("LongParameterList") // the ports of each use case
class UseCases {
    private val time = TimeSource.system()

    @Bean
    fun post(
        webhooks: Webhooks,
        deliveries: Deliveries,
    ) = Post(webhooks, deliveries)

    @Bean
    fun manageKeys(
        work: Work,
        log: CommandLog,
        keys: ApiKeys,
        accounts: KeyAccounts,
        trail: Trail,
    ) = ManageKeys(work, log, keys, accounts, trail, time)

    @Bean
    fun manageWebhooks(
        work: Work,
        log: CommandLog,
        post: Post,
        caller: Caller,
        trail: Trail,
    ) = ManageWebhooks(work, log, post, caller, trail, time)

    @Bean
    fun tellNews(
        work: Work,
        handled: HandledEvents,
        queue: Queue,
        post: Post,
        caller: Caller,
        tally: Tally,
    ) = TellNews(work, handled, queue, post, caller, Outcomes(tally, time))
}

/** What this service listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun members() = topic(NewsListener.MEMBERS)

    @Bean
    fun memberDeadLetters() = topic("${NewsListener.MEMBERS}-dlt")

    @Bean
    fun bookings() = topic(NewsListener.BOOKINGS)

    @Bean
    fun bookingDeadLetters() = topic("${NewsListener.BOOKINGS}-dlt")

    @Bean
    fun appointments() = topic(NewsListener.APPOINTMENTS)

    @Bean
    fun appointmentDeadLetters() = topic("${NewsListener.APPOINTMENTS}-dlt")

    @Bean
    fun tenants() = topic(TenantListener.TOPIC)

    @Bean
    fun tenantDeadLetters() = topic("${TenantListener.TOPIC}-dlt")

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}
