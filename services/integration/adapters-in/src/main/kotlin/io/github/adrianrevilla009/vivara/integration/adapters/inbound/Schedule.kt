package io.github.adrianrevilla009.vivara.integration.adapters.inbound

import io.github.adrianrevilla009.vivara.integration.application.TellNews
import jakarta.annotation.PreDestroy
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler
import org.springframework.stereotype.Component
import java.util.concurrent.Executors

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class Scheduling {
    /** With virtual threads Spring runs all fixed delays on one thread; here each needs its own. */
    @Bean
    fun taskScheduler() = ThreadPoolTaskScheduler().apply { poolSize = 2 }
}

@Component
class TellingSchedule(
    private val tell: TellNews,
) {
    /** Fewer than there are connections to the database, which requests need too. */
    private val threads = Executors.newFixedThreadPool(AT_ONCE, Thread.ofVirtual().name("webhook-", 0).factory())

    @Scheduled(fixedDelayString = "\${vivara.webhooks.every}")
    fun sendDue() {
        do {
            val isMore = tell.sendDue(threads)
        } while (isMore)
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT6H")
    fun forgetOld() = tell.forgetOld()

    @PreDestroy
    fun stop() = threads.shutdown()

    private companion object {
        const val AT_ONCE = 6
    }
}
