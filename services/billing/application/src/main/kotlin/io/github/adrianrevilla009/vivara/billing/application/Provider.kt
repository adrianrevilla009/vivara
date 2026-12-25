package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.CheckoutRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceStatus
import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.PaymentRef
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.billing.domain.Subscription
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionRef
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.net.URI
import java.time.Instant

/** The payment provider could not be reached or refused; trying again may help. */
open class ProviderFailure(
    message: String,
    cause: Throwable? = null,
    /** Whether the same request may succeed later. */
    val isTemporary: Boolean = true,
) : RuntimeException(message, cause)

/** What a subscription was made for, as we wrote it on it. */
data class SubscriptionFacts(
    val subscription: Subscription,
    val purchase: PurchaseId?,
    val tenant: TenantId?,
    val plan: Plan?,
)

data class InvoiceFacts(
    val ref: InvoiceRef,
    val number: String?,
    val paid: Money,
    val due: Money,
    val status: InvoiceStatus,
    val page: String?,
    val pdf: String?,
    val issuedAt: Instant,
    /** Until when it pays a subscription. */
    val periodEnd: Instant?,
    /** For a single purchase; a subscription names it itself. */
    val purchase: PurchaseId?,
    val subscription: SubscriptionRef?,
)

data class CheckoutFacts(
    val purchase: PurchaseId?,
    val isPaid: Boolean,
    val isExpired: Boolean,
    val payment: PaymentRef?,
)

/** All of a payment was paid back. */
data class RefundFacts(
    val payment: PaymentRef,
    /** What was bought, as we wrote it on the payment. */
    val purchase: PurchaseId?,
)

/** A page of the provider. */
data class CheckoutPage(
    val ref: CheckoutRef,
    val url: URI,
)

/** Where a person pays. Cards never pass through this platform. */
interface Checkout {
    /** The page on which [purchase] is paid to [account]. */
    fun purchase(
        tenant: TenantId,
        account: AccountRef,
        purchase: Purchase,
    ): CheckoutPage

    /** The page on which a tenant subscribes to a plan of the platform. */
    fun plan(
        tenant: TenantId,
        plan: Plan,
        trial: Boolean,
        key: String,
    ): URI
}

/** The accounts through which tenants are paid. */
interface PayoutAccounts {
    fun open(tenant: TenantId): Account

    /** The page on which the tenant tells the provider about itself. */
    fun onboarding(account: AccountRef): URI

    fun read(account: AccountRef): Account
}

/** What the provider says now. Messages only say where to look, so their order and repetition do not matter. */
interface Facts {
    fun checkout(
        account: AccountRef,
        id: String,
    ): CheckoutFacts

    /** [account] null is the platform itself. */
    fun subscription(
        account: AccountRef?,
        ref: SubscriptionRef,
    ): SubscriptionFacts

    fun invoice(
        account: AccountRef?,
        ref: InvoiceRef,
    ): InvoiceFacts

    /** Null unless all of the charge was paid back. */
    fun refunded(
        account: AccountRef,
        charge: String,
    ): RefundFacts?

    /** Invoices that were issued from [from] to [to] and are paid. */
    fun paidInvoices(
        account: AccountRef,
        from: Instant,
        to: Instant,
    ): Map<InvoiceRef, Money>
}

/** Changes of what was sold already. */
interface Changes {
    /** All of it; repeating it does nothing. */
    fun refund(
        account: AccountRef,
        purchase: Purchase,
    )

    /** Ends with the period that is paid. */
    fun end(
        account: AccountRef?,
        ref: SubscriptionRef,
    ): Subscription

    /** Ends at once; one that is over already is fine. [account] null is the platform itself. */
    fun stop(
        account: AccountRef?,
        ref: SubscriptionRef,
    )

    /** From now on; what was paid already counts. */
    fun switch(
        ref: SubscriptionRef,
        plan: Plan,
    ): Subscription
}
