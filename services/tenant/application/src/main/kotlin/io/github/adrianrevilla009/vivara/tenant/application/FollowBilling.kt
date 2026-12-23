package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import java.time.Instant

/** A tenant has the plan it pays for. Operators may still give it another one, until the next payment changes. */
class FollowBilling(
    private val work: Work,
    private val tenants: Tenants,
    private val announce: Announcer,
) {
    /** The newest counts: repeats and older news change nothing, and neither does news about a tenant nobody knows. */
    fun planPaid(
        id: TenantId,
        plan: Plan,
        at: Instant,
    ) {
        work.inTenant(id) {
            val tenant = tenants.lock(id)
            if (tenant == null || tenant.planPaidAt?.let { at < it } == true) return@inTenant
            val changed = tenant.copy(plan = plan, planPaidAt = at)
            tenants.save(changed)
            if (tenant.plan != plan) {
                announce.events.entitlementsChanged(changed)
                val details = mapOf("plan" to plan.name)
                announce.trail.record(id, Actor.System, "tenant.plan-changed", "tenant" to "$id", details)
            }
        }
    }
}
