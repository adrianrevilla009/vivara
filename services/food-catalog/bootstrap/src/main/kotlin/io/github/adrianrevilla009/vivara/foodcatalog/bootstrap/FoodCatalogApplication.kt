package io.github.adrianrevilla009.vivara.foodcatalog.bootstrap

import io.github.adrianrevilla009.vivara.foodcatalog.application.CommandLog
import io.github.adrianrevilla009.vivara.foodcatalog.application.FindFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.Foods
import io.github.adrianrevilla009.vivara.foodcatalog.application.ManageOwnFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.OwnFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.Trail
import io.github.adrianrevilla009.vivara.foodcatalog.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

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
}
