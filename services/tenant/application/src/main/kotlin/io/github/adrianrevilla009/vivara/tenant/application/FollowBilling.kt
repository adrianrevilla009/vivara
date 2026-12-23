package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.tenant.domain.Plan

/** A tenant has the plan it pays for. Operators may still give it another one, until the next payment changes. */
class FollowBilling(
    private val work: Work,
    private val tenants: Tenants,
    private val announce: Announcer,
) {
    /** Repeats change nothing, and neither does news about a tenant nobody knows. */
    fun planPaid(
        id: TenantId,
        plan: Plan,
    ) {
        work.inTenant(id) {
            val tenant = tenants.lock(id)
            if (tenant != null && tenant.plan != plan) {
                val changed = tenant.copy(plan = plan)
                tenants.save(changed)
                announce.events.entitlementsChanged(changed)
                val details = mapOf("plan" to plan.name)
                announce.trail.record(id, Actor.System, "tenant.plan-changed", "tenant" to "$id", details)
            }
        }
    }
}
