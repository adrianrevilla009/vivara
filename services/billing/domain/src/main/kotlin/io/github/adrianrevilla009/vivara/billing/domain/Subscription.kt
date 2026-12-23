package io.github.adrianrevilla009.vivara.billing.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Instant

enum class SubscriptionStatus {
    ACTIVE,

    /** A payment failed; the provider tries again. */
    PAST_DUE,
    ENDED,
}

/** A subscription as the payment provider sees it now. */
data class Subscription(
    val ref: SubscriptionRef,
    val status: SubscriptionStatus,
    /** It ends with the period that is paid, because somebody cancelled it. */
    val ending: Boolean,
    val periodEnd: Instant?,
)

/** A purchase that is paid every month. */
data class Membership(
    val purchase: PurchaseId,
    val person: ActorId,
    val name: ProductName,
    val monthlyCredits: Int?,
    val subscription: Subscription,
    /** Until when invoices are paid. */
    val paidUntil: Instant?,
) {
    /** Whether classes cost no credits. A payment that is late does not lock anybody out before the period ends. */
    fun coversEverything(now: Instant) = monthlyCredits == null && paidUntil != null && now < paidUntil

    fun paid(until: Instant?) = copy(paidUntil = listOfNotNull(paidUntil, until).maxOrNull())
}

/** What a tenant pays the platform for. The tenant service knows the limits of each plan. */
enum class Plan(
    val price: Money,
) {
    STARTER(Money.FREE),
    GROWTH(Money(4_900)),
    UNLIMITED(Money(14_900)),
    ;

    val isFree get() = price == Money.FREE

    companion object {
        /** Before the first payment, once per tenant. */
        const val TRIAL_DAYS = 14
    }
}

/** What a tenant has booked with the platform. */
data class TenantPlan(
    val plan: Plan,
    val subscription: Subscription,
) {
    /** What the tenant may use. A late payment changes nothing until the provider gives up. */
    val inForce: Plan get() = if (subscription.status == SubscriptionStatus.ENDED) Plan.STARTER else plan
}

enum class InvoiceStatus { OPEN, PAID, VOID }

/** An invoice the payment provider wrote. Its pages show the document itself. */
data class Invoice(
    val ref: InvoiceRef,
    /** Null for what the tenant pays the platform. */
    val person: ActorId?,
    val number: String?,
    val amount: Money,
    val status: InvoiceStatus,
    val page: String?,
    val pdf: String?,
    val issuedAt: Instant,
)
