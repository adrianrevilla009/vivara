package io.github.adrianrevilla009.vivara.nutrition.bootstrap

import io.github.adrianrevilla009.vivara.nutrition.adapters.inbound.ConsentListener
import io.github.adrianrevilla009.vivara.nutrition.application.Book
import io.github.adrianrevilla009.vivara.nutrition.application.Catalog
import io.github.adrianrevilla009.vivara.nutrition.application.CommandLog
import io.github.adrianrevilla009.vivara.nutrition.application.Consents
import io.github.adrianrevilla009.vivara.nutrition.application.Diary
import io.github.adrianrevilla009.vivara.nutrition.application.DiaryEvents
import io.github.adrianrevilla009.vivara.nutrition.application.FollowConsents
import io.github.adrianrevilla009.vivara.nutrition.application.KeepDiary
import io.github.adrianrevilla009.vivara.nutrition.application.KeepRecipes
import io.github.adrianrevilla009.vivara.nutrition.application.KeepTargets
import io.github.adrianrevilla009.vivara.nutrition.application.Recipes
import io.github.adrianrevilla009.vivara.nutrition.application.TargetEvents
import io.github.adrianrevilla009.vivara.nutrition.application.Targets
import io.github.adrianrevilla009.vivara.nutrition.application.Trail
import io.github.adrianrevilla009.vivara.nutrition.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.nutrition"])
class NutritionApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<NutritionApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
class UseCases {
    @Bean
    @Suppress("LongParameterList") // one per port of the diary
    fun book(
        diary: Diary,
        consents: Consents,
        events: DiaryEvents,
        trail: Trail,
        targets: Targets,
        recipes: Recipes,
    ) = Book(diary, consents, events, trail, targets, recipes)

    @Bean
    fun keepTargets(
        work: Work,
        targets: Targets,
        consents: Consents,
        events: TargetEvents,
    ) = KeepTargets(work, targets, consents, events, TimeSource.system())

    @Bean
    fun keepRecipes(
        work: Work,
        log: CommandLog,
        catalog: Catalog,
        recipes: Recipes,
    ) = KeepRecipes(work, log, catalog, recipes, TimeSource.system())

    @Bean
    fun keepDiary(
        work: Work,
        log: CommandLog,
        catalog: Catalog,
        book: Book,
    ) = KeepDiary(work, log, catalog, book, TimeSource.system())

    @Bean
    fun followConsents(
        work: Work,
        consents: Consents,
    ) = FollowConsents(work, consents)
}

/** What this service writes and listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun diary() = topic("vivara.nutrition.diary.v1")

    @Bean
    fun targets() = topic("vivara.nutrition.target.v1")

    @Bean
    fun people(): NewTopic =
        TopicBuilder
            .name(ConsentListener.TOPIC)
            .partitions(PARTITIONS)
            .config("retention.ms", "-1") // as the identity service creates it
            .build()

    @Bean
    fun peopleDeadLetters() = topic("${ConsentListener.TOPIC}-dlt")

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}
