package io.github.adrianrevilla009.vivara.identity.bootstrap

import io.github.adrianrevilla009.vivara.identity.application.Decisions
import io.github.adrianrevilla009.vivara.identity.application.EraseAccounts
import io.github.adrianrevilla009.vivara.identity.application.ErasureRequests
import io.github.adrianrevilla009.vivara.identity.application.Erasures
import io.github.adrianrevilla009.vivara.identity.application.ManagePeople
import io.github.adrianrevilla009.vivara.identity.application.People
import io.github.adrianrevilla009.vivara.identity.application.PeopleEvents
import io.github.adrianrevilla009.vivara.identity.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.identity"])
class IdentityApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<IdentityApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
@Suppress("LongParameterList") // the ports of each use case
class Wiring {
    @Bean
    fun time(): TimeSource = TimeSource.system()

    @Bean
    fun managePeople(
        work: Work,
        people: People,
        decisions: Decisions,
        erasures: Erasures,
        events: PeopleEvents,
        time: TimeSource,
    ) = ManagePeople(work, people, decisions, erasures, events, time)

    @Bean
    fun eraseAccounts(
        work: Work,
        people: People,
        erasures: Erasures,
        requests: ErasureRequests,
        @Value("\${vivara.erasure.services}") services: Set<String>,
        time: TimeSource,
    ) = EraseAccounts(work, people, erasures, requests, services, time)

    /** Created at start-up when the broker does not have it. */
    @Bean
    fun userTopic(): NewTopic =
        TopicBuilder
            .name("vivara.identity.user.v1")
            .partitions(PARTITIONS)
            .config("retention.ms", "-1") // a service that starts later needs to know every consent
            .build()

    private companion object {
        const val PARTITIONS = 3
    }
}
