package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionRef
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.billing.domain.TenantPlan
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource

/** What the provider reports about the plans that tenants pay to the platform. See [TakeNews]. */
@Suppress("LongParameterList") // the ports of the use case
class TakePlanNews(
    private val work: Work,
    private val news: News,
    private val plans: TenantPlans,
    private val invoices: Invoices,
    private val facts: Facts,
    private val changes: Changes,
    private val events: BillingEvents,
    private val time: TimeSource,
) {
    /** Fails when the provider cannot be asked; then it sends the message again. */
    fun take(message: Message) {
        when (message.subject) {
            Subject.SUBSCRIPTION -> {
                ofPlan(message, SubscriptionRef(message.about)) {}
            }

            Subject.INVOICE -> {
                val invoice = facts.invoice(null, InvoiceRef(message.about))
                invoice.subscription?.let { ref ->
                    ofPlan(message, ref) {
                        invoices.save(facts.invoice(null, invoice.ref).toInvoice(null), 0, null)
                    }
                }
            }

            // The platform sells nothing else and is no customer of itself.
            Subject.CHECKOUT, Subject.ACCOUNT, Subject.CHARGE -> {}
        }
    }

    /** The first look says which tenant it is about, and that never changes. The second one counts. */
    private fun ofPlan(
        message: Message,
        ref: SubscriptionRef,
        also: () -> Unit,
    ) {
        val tenant = facts.subscription(null, ref).tenant ?: return
        work.withProvider(tenant) {
            if (news.isNew(message.id)) {
                also()
                plan(tenant, facts.subscription(null, ref))
            }
        }
    }

    private fun plan(
        tenant: TenantId,
        now: SubscriptionFacts,
    ) {
        val changed = TenantPlan(now.plan ?: return, now.subscription)
        val known = plans.current()
        val isRunning = changed.subscription.status != SubscriptionStatus.ENDED
        when {
            known == changed -> {}

            known == null || known.subscription.ref == changed.subscription.ref -> {
                take(tenant, changed)
            }

            // The end of an old subscription says nothing about the one that replaced it.
            !isRunning -> {}

            known.subscription.status == SubscriptionStatus.ENDED -> {
                take(tenant, changed)
            }

            // Two people chose at the same time. The tenant pays for one plan only.
            else -> {
                changes.stop(null, changed.subscription.ref)
            }
        }
    }

    private fun take(
        tenant: TenantId,
        changed: TenantPlan,
    ) {
        plans.save(changed)
        events.planChanged(tenant, changed, time.now())
    }
}
