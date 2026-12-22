package io.github.adrianrevilla009.vivara.dataloader.bootstrap

import io.github.adrianrevilla009.vivara.dataloader.application.Background
import io.github.adrianrevilla009.vivara.dataloader.application.CommandLog
import io.github.adrianrevilla009.vivara.dataloader.application.Feeds
import io.github.adrianrevilla009.vivara.dataloader.application.FoodEvents
import io.github.adrianrevilla009.vivara.dataloader.application.LoadFoods
import io.github.adrianrevilla009.vivara.dataloader.application.Quarantine
import io.github.adrianrevilla009.vivara.dataloader.application.Runs
import io.github.adrianrevilla009.vivara.dataloader.application.Staging
import io.github.adrianrevilla009.vivara.dataloader.application.Stores
import io.github.adrianrevilla009.vivara.dataloader.application.Trail
import io.github.adrianrevilla009.vivara.dataloader.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.dataloader"])
class DataLoaderApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<DataLoaderApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
class Wiring {
    @Bean
    fun stores(
        runs: Runs,
        staging: Staging,
        quarantine: Quarantine,
    ) = Stores(runs, staging, quarantine)

    @Bean
    @Suppress("LongParameterList") // the ports of the use case
    fun loadFoods(
        work: Work,
        log: CommandLog,
        feeds: Feeds,
        stores: Stores,
        events: FoodEvents,
        trail: Trail,
        background: Background,
    ) = LoadFoods(work, log, feeds, stores, events, trail, background, TimeSource.system())

    /** Created at start-up when the broker does not have it. */
    @Bean
    fun foodsTopic(): NewTopic = TopicBuilder.name("vivara.data-loader.foods.v1").partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}
