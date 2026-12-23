package io.github.adrianrevilla009.vivara.photoanalysis.bootstrap

import io.github.adrianrevilla009.vivara.photoanalysis.adapters.inbound.ConsentListener
import io.github.adrianrevilla009.vivara.photoanalysis.adapters.inbound.PlanListener
import io.github.adrianrevilla009.vivara.photoanalysis.application.Analyses
import io.github.adrianrevilla009.vivara.photoanalysis.application.AnalysisEvents
import io.github.adrianrevilla009.vivara.photoanalysis.application.AskAboutFood
import io.github.adrianrevilla009.vivara.photoanalysis.application.CommandLog
import io.github.adrianrevilla009.vivara.photoanalysis.application.Consents
import io.github.adrianrevilla009.vivara.photoanalysis.application.Desk
import io.github.adrianrevilla009.vivara.photoanalysis.application.FollowOthers
import io.github.adrianrevilla009.vivara.photoanalysis.application.FoodModel
import io.github.adrianrevilla009.vivara.photoanalysis.application.Jobs
import io.github.adrianrevilla009.vivara.photoanalysis.application.Photos
import io.github.adrianrevilla009.vivara.photoanalysis.application.Plans
import io.github.adrianrevilla009.vivara.photoanalysis.application.ReadFood
import io.github.adrianrevilla009.vivara.photoanalysis.application.UsageBook
import io.github.adrianrevilla009.vivara.photoanalysis.application.Work
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.photoanalysis"])
class PhotoAnalysisApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<PhotoAnalysisApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
@Suppress("LongParameterList") // the ports of each use case
class UseCases {
    @Bean
    fun time(): TimeSource = TimeSource.system()

    @Bean
    fun desk(
        analyses: Analyses,
        jobs: Jobs,
        usage: UsageBook,
        plans: Plans,
        consents: Consents,
    ) = Desk(analyses, jobs, usage, plans, consents)

    @Bean
    fun askAboutFood(
        work: Work,
        log: CommandLog,
        desk: Desk,
        photos: Photos,
        model: FoodModel,
        events: AnalysisEvents,
        time: TimeSource,
    ) = AskAboutFood(work, log, desk, photos, model, events, time)

    @Bean
    fun readFood(
        work: Work,
        desk: Desk,
        model: FoodModel,
        events: AnalysisEvents,
        @Value("\${vivara.model.dollars-per-month}") dollars: Long,
        time: TimeSource,
    ) = ReadFood(work, desk, model, events, Micros(dollars * MICROS), time)

    @Bean
    fun followOthers(
        work: Work,
        desk: Desk,
    ) = FollowOthers(work, desk)

    private companion object {
        const val MICROS = 1_000_000
    }
}

/** What this service writes and listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun analyses() = topic("vivara.photo-analysis.analysis.v1")

    @Bean
    fun people() = topic(ConsentListener.TOPIC, "retention.ms" to "-1") // as the identity service creates it

    @Bean
    fun peopleDeadLetters() = topic("${ConsentListener.TOPIC}-dlt")

    @Bean
    fun tenants() = topic(PlanListener.TOPIC)

    @Bean
    fun tenantsDeadLetters() = topic("${PlanListener.TOPIC}-dlt")

    private fun topic(
        name: String,
        vararg settings: Pair<String, String>,
    ): NewTopic =
        TopicBuilder
            .name(name)
            .partitions(PARTITIONS)
            .configs(settings.toMap())
            .build()

    private companion object {
        const val PARTITIONS = 3
    }
}
