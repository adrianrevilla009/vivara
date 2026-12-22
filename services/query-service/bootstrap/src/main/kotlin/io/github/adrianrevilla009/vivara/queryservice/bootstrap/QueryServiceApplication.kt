package io.github.adrianrevilla009.vivara.queryservice.bootstrap

import io.github.adrianrevilla009.vivara.queryservice.adapters.inbound.NutritionListener
import io.github.adrianrevilla009.vivara.queryservice.application.FollowNutrition
import io.github.adrianrevilla009.vivara.queryservice.application.NutritionView
import io.github.adrianrevilla009.vivara.queryservice.application.ReadNutrition
import io.github.adrianrevilla009.vivara.queryservice.application.Trail
import io.github.adrianrevilla009.vivara.queryservice.application.Work
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.queryservice"])
class QueryServiceApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<QueryServiceApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
class UseCases {
    @Bean
    fun followNutrition(
        work: Work,
        view: NutritionView,
    ) = FollowNutrition(work, view)

    @Bean
    fun readNutrition(
        work: Work,
        view: NutritionView,
        trail: Trail,
    ) = ReadNutrition(work, view, trail)
}

/** What this service listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun days() = topic(NutritionListener.DAYS)

    @Bean
    fun dayDeadLetters() = topic("${NutritionListener.DAYS}-dlt")

    @Bean
    fun targets() = topic(NutritionListener.TARGETS)

    @Bean
    fun targetDeadLetters() = topic("${NutritionListener.TARGETS}-dlt")

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}
