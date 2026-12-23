package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.Invoice
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.Subscription
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.billing.domain.TenantPlan
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.net.URI
import java.util.Optional

data class PlanView(
    /** Null for a tenant that never paid for one. */
    val plan: TenantPlan?,
    val invoices: List<Invoice>,
)

/** How a tenant is paid, and what it pays the platform. */
@Suppress("LongParameterList") // the ports of the use case
class RunAccount(
    private val work: Work,
    private val accounts: Accounts,
    private val plans: TenantPlans,
    private val invoices: Invoices,
    private val payouts: PayoutAccounts,
    private val checkout: Checkout,
    private val changes: Changes,
    private val events: BillingEvents,
    private val trail: Trail,
    private val time: TimeSource,
) {
    /** Null until the tenant asked for one. */
    fun account(context: RequestContext): Outcome<Refusal, Account?> =
        context.ifMay(BILLING_MANAGE) { Outcome.success(current(context)) }

    private fun current(context: RequestContext): Account? =
        work.run(context.tenantId) { Optional.ofNullable(accounts.current()) }.orElse(null)

    /** Opens an account when there is none, and says where the tenant tells the provider about itself. */
    fun onboard(context: RequestContext): Outcome<Refusal, URI> =
        context.ifMay(BILLING_MANAGE) {
            providing {
                val account = current(context) ?: payouts.open(context.tenantId).also { keep(context, it) }
                payouts.onboarding(account.ref)
            }
        }

    private fun keep(
        context: RequestContext,
        account: Account,
    ) {
        work.run(context.tenantId) {
            accounts.save(account)
            val target = "account" to account.ref.value
            trail.record(context.tenantId, context.actor, "account.opened", target, emptyMap())
        }
    }

    fun plan(context: RequestContext): Outcome<Refusal, PlanView> =
        context.ifMay(BILLING_MANAGE) {
            work.run(context.tenantId) {
                Outcome.success(PlanView(plans.current(), invoices.of(null, MOST_INVOICES)))
            }
        }

    /** Null when the plan is changed at once; otherwise the page where the first payment is agreed. */
    fun choose(
        context: RequestContext,
        key: IdempotencyKey,
        plan: Plan,
    ): Outcome<Refusal, URI?> =
        context.ifMay(BILLING_MANAGE) {
            val known = work.run(context.tenantId) { Optional.ofNullable(plans.current()) }.orElse(null)
            val running = known?.takeIf { it.subscription.status != SubscriptionStatus.ENDED }
            when {
                plan.isFree || running?.plan == plan -> {
                    refused(Refusal.SAME_PLAN)
                }

                running == null -> {
                    providing {
                        checkout.plan(context.tenantId, plan, trial = known == null, "${context.tenantId}:$key")
                    }
                }

                else -> {
                    change(context, "plan.changed", plan) { changes.switch(running.subscription.ref, plan) }
                        .map { null }
                }
            }
        }

    /** The plan ends with the period that is paid. */
    fun end(context: RequestContext): Outcome<Refusal, Unit> =
        context.ifMay(BILLING_MANAGE) {
            val known = work.run(context.tenantId) { Optional.ofNullable(plans.current()) }.orElse(null)
            val running = known?.takeIf { it.subscription.status != SubscriptionStatus.ENDED }
            if (running == null) {
                refused(Refusal.SAME_PLAN)
            } else {
                change(context, "plan.ended", running.plan) { changes.end(null, running.subscription.ref) }
            }
        }

    private fun change(
        context: RequestContext,
        action: String,
        plan: Plan,
        ask: () -> Subscription,
    ): Outcome<Refusal, Unit> =
        providing(ask).flatMap { subscription ->
            work.run(context.tenantId) {
                val changed = TenantPlan(plan, subscription)
                plans.save(changed)
                events.planChanged(context.tenantId, changed, time.now())
                val target = "subscription" to subscription.ref.value
                trail.record(context.tenantId, context.actor, action, target, mapOf("plan" to plan.name))
                Outcome.success(Unit)
            }
        }

    private companion object {
        const val MOST_INVOICES = 24
    }
}
