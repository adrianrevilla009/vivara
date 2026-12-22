package io.github.adrianrevilla009.vivara.queryservice.application

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.queryservice.domain.DiaryDay
import io.github.adrianrevilla009.vivara.queryservice.domain.Overview
import io.github.adrianrevilla009.vivara.queryservice.domain.Period
import io.github.adrianrevilla009.vivara.queryservice.domain.Target

/** Runs work in one transaction that sees what [person] keeps in [tenant]. */
interface Work {
    fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T
}

/** What we know of the person in the transaction. Saving something older than what is known changes nothing. */
interface NutritionView {
    fun save(day: DiaryDay)

    fun save(target: Target)

    fun daysIn(period: Period): List<DiaryDay>

    /** Those that hold on some day of [period]. */
    fun targetsIn(period: Period): List<Target>
}

/** Tells the audit log who read health data of whom; never what it says. */
fun interface Trail {
    fun read(
        tenant: TenantId,
        reader: Actor,
        person: ActorId,
    )
}

/** Follows the nutrition service. Events may come twice or out of order. */
class FollowNutrition(
    private val work: Work,
    private val view: NutritionView,
) {
    fun day(
        tenant: TenantId,
        person: ActorId,
        day: DiaryDay,
    ) = work.run(tenant, person) { view.save(day) }

    fun target(
        tenant: TenantId,
        person: ActorId,
        target: Target,
    ) = work.run(tenant, person) { view.save(target) }
}

/** People see their own days only. */
class ReadNutrition(
    private val work: Work,
    private val view: NutritionView,
    private val trail: Trail,
) {
    fun overview(
        context: RequestContext,
        period: Period,
    ): Overview {
        val person = (context.actor as Actor.User).id
        return work.run(context.tenantId, person) {
            trail.read(context.tenantId, context.actor, person)
            Overview(view.daysIn(period), view.targetsIn(period))
        }
    }
}
