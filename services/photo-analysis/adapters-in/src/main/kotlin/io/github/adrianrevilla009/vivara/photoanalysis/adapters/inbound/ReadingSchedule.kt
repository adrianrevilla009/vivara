package io.github.adrianrevilla009.vivara.photoanalysis.adapters.inbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.ReadFood
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler
import org.springframework.stereotype.Component

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class Scheduling {
    /** With virtual threads Spring runs all fixed delays on one; a slow model must not hold back the rest. */
    @Bean
    fun taskScheduler() = ThreadPoolTaskScheduler().apply { poolSize = 2 }
}

/** One question at a time for each instance: a small model on one machine is not faster with two. */
@Component
class ReadingSchedule(
    private val read: ReadFood,
) {
    @Scheduled(fixedDelayString = "\${vivara.reading.every:PT1S}")
    fun readDue() {
        while (read.readDue() > 0) {
            // There may be more.
        }
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT24H")
    fun forgetOld() {
        val gone = read.forgetOld()
        if (gone > 0) LOG.info("{} old analyses were removed", gone)
    }

    private companion object {
        val LOG = LoggerFactory.getLogger(ReadingSchedule::class.java)
    }
}
