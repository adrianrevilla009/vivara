package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.PlanClasses
import io.github.adrianrevilla009.vivara.booking.application.SettlePayments
import io.github.adrianrevilla009.vivara.booking.application.Work
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class Scheduling

/** Keeps the next weeks full of classes. Several instances may do it at once: each tenant is planned one at a time. */
@Component
class PlanningSchedule(
    private val work: Work,
    private val plan: PlanClasses,
    private val settle: SettlePayments,
) {
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    @Suppress("TooGenericExceptionCaught") // one tenant's trouble must not stop the others
    fun planAhead() =
        work.tenantsWithWeeklyClasses().forEach { tenant ->
            try {
                plan.planAhead(tenant)
            } catch (failure: RuntimeException) {
                LOG.error("Classes of tenant {} were not planned", tenant, failure)
            }
        }

    /** Seats whose payment nobody answered go to others. */
    @Scheduled(fixedDelayString = "PT15S")
    fun giveUp() = settle.giveUp()

    private companion object {
        val LOG = LoggerFactory.getLogger(PlanningSchedule::class.java)
    }
}
