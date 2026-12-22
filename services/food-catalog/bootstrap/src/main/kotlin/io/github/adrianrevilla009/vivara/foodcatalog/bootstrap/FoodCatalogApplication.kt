package io.github.adrianrevilla009.vivara.foodcatalog.bootstrap

import io.github.adrianrevilla009.vivara.foodcatalog.adapters.inbound.FoodsLoadedListener
import io.github.adrianrevilla009.vivara.foodcatalog.application.CommandLog
import io.github.adrianrevilla009.vivara.foodcatalog.application.FindFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.Foods
import io.github.adrianrevilla009.vivara.foodcatalog.application.GlobalFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.ImportFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.ManageOwnFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.OwnFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.Trail
import io.github.adrianrevilla009.vivara.foodcatalog.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.foodcatalog"])
class FoodCatalogApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<FoodCatalogApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
class UseCases {
    @Bean
    fun findFoods(
        work: Work,
        foods: Foods,
    ) = FindFoods(work, foods)

    @Bean
    fun manageOwnFoods(
        work: Work,
        log: CommandLog,
        foods: Foods,
        own: OwnFoods,
        trail: Trail,
    ) = ManageOwnFoods(work, log, foods, own, trail, TimeSource.system())

    @Bean
    fun importFoods(
        work: Work,
        foods: GlobalFoods,
    ) = ImportFoods(work, foods)
}

/** What this service listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun loadedFoods() = topic(FoodsLoadedListener.TOPIC)

    @Bean
    fun loadedFoodsDeadLetters() = topic("${FoodsLoadedListener.TOPIC}-dlt")

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}
