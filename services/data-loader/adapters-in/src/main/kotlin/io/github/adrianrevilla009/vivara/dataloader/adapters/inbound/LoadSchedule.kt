package io.github.adrianrevilla009.vivara.dataloader.adapters.inbound

import io.github.adrianrevilla009.vivara.dataloader.application.LoadFoods
import io.github.adrianrevilla009.vivara.dataloader.domain.Source
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.SchedulingConfigurer
import org.springframework.scheduling.config.ScheduledTaskRegistrar

/** When to load by itself: a cron expression (UTC) per source. Without one, only operators start loads. */
@ConfigurationProperties("vivara.schedule")
data class ScheduleProperties(
    val loads: Map<Source, String> = emptyMap(),
)

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(ScheduleProperties::class)
class LoadSchedule(
    private val load: LoadFoods,
    private val properties: ScheduleProperties,
) : SchedulingConfigurer {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun configureTasks(tasks: ScheduledTaskRegistrar) {
        tasks.addFixedDelayTask(load::beat, LoadFoods.HEARTBEAT)
        properties.loads.filterValues { it.isNotBlank() }.forEach { (source, cron) ->
            tasks.addCronTask({ start(source) }, cron)
        }
    }

    /** Every pod does this; the first one wins, and the others are told that the source is being loaded. */
    private fun start(source: Source) {
        when (val result = load.start(Actor.System, IdempotencyKey("${UuidV7.generate()}"), source)) {
            is Outcome.Success -> log.info("Load {} of {} started by its schedule", result.value, source)
            is Outcome.Failure -> log.info("The scheduled load of {} did not start: {}", source, result.error)
        }
    }
}
