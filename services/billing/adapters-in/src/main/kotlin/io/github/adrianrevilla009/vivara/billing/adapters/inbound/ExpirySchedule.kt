package io.github.adrianrevilla009.vivara.billing.adapters.inbound

import io.github.adrianrevilla009.vivara.billing.application.KeepCredits
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class Scheduling

/** Credits that ran out cannot be spent at once; writing them off can take a while. */
@Component
class ExpirySchedule(
    private val keep: KeepCredits,
) {
    @Scheduled(fixedDelayString = "\${vivara.expiry.every}")
    fun expire() = keep.expire()
}
