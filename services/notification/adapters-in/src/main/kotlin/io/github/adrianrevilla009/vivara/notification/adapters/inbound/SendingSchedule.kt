package io.github.adrianrevilla009.vivara.notification.adapters.inbound

import io.github.adrianrevilla009.vivara.notification.application.SendMessages
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler
import org.springframework.stereotype.Component

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class Scheduling {
    /** With virtual threads Spring runs all fixed delays on one thread; here each needs its own. */
    @Bean
    fun taskScheduler() = ThreadPoolTaskScheduler().apply { poolSize = Channel.entries.size + 1 }
}

/** Each channel has its own turn, so that a slow mail server does not hold back web push. */
@Component
class SendingSchedule(
    private val send: SendMessages,
) {
    @Scheduled(fixedDelayString = "\${vivara.sending.every}")
    fun mails() = sendAll(Channel.EMAIL)

    @Scheduled(fixedDelayString = "\${vivara.sending.every}")
    fun pushes() = sendAll(Channel.PUSH)

    private fun sendAll(channel: Channel) {
        do {
            val sent = send.sendDue(channel)
        } while (sent == SendMessages.BATCH)
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT24H")
    fun forgetOld() = send.forgetOld()
}
