package io.github.adrianrevilla009.vivara.identity.bootstrap

import io.github.adrianrevilla009.vivara.identity.application.Decisions
import io.github.adrianrevilla009.vivara.identity.application.ManagePeople
import io.github.adrianrevilla009.vivara.identity.application.People
import io.github.adrianrevilla009.vivara.identity.application.PeopleEvents
import io.github.adrianrevilla009.vivara.identity.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.admin.NewTopic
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
class Wiring {
    @Bean
    fun managePeople(
        work: Work,
        people: People,
        decisions: Decisions,
        events: PeopleEvents,
    ) = ManagePeople(work, people, decisions, events, TimeSource.system())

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
