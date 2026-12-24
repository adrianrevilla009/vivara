package io.github.adrianrevilla009.vivara.videosessions.adapters.inbound

import io.github.adrianrevilla009.vivara.videosessions.application.HoldSessions
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class Scheduling

/** Closes what nobody closed. */
@Component
class TidySchedule(
    private val hold: HoldSessions,
) {
    @Scheduled(fixedDelayString = "\${vivara.tidy.every:PT1M}")
    fun tidy() = hold.tidy()
}
