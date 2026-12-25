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
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.net.URI
import java.time.Duration
import java.time.Instant

private val MONTH: Duration = Duration.ofDays(30)

/** What the provider would say. [asked] is called on every call. */
class MemoryProvider(
    private val time: TimeSource,
    private val asked: () -> Unit,
) : Checkout,
    PayoutAccounts,
    Facts,
    Changes {
    var isAway = false
    var takesMoney = true
    var opened = 0
    val refunded = mutableListOf<PurchaseId>()
    val stopped = mutableListOf<SubscriptionRef>()
    val trials = mutableListOf<Boolean>()
    val subscriptions = mutableMapOf<SubscriptionRef, SubscriptionFacts>()
    val invoices = linkedMapOf<InvoiceRef, InvoiceFacts>()
    val checkouts = mutableMapOf<String, CheckoutFacts>()

    /** A pack that was paid, as the invoice says. */
    fun paid(
        purchase: Purchase,
        id: String = "in_${purchase.id}",
    ): InvoiceRef {
        checkouts["cs_${purchase.id}"] =
            CheckoutFacts(purchase.id, isPaid = true, isExpired = false, PaymentRef("pi_${purchase.id}"))
        return invoice(id, purchase.price, purchase.id, null)
    }

    /** A month of a membership that was paid. */
    fun month(
        purchase: Purchase,
        id: String,
        status: InvoiceStatus = InvoiceStatus.PAID,
    ): InvoiceRef {
        val ref = SubscriptionRef("sub_${purchase.id}")
        subscriptions.putIfAbsent(ref, SubscriptionFacts(active(ref), purchase.id, null, null))
        return invoice(id, purchase.price, null, ref, status)
    }

    fun plan(
        tenant: TenantId,
        plan: Plan,
        id: String = "sub_plan",
    ): SubscriptionRef {
        val ref = SubscriptionRef(id)
        subscriptions[ref] = SubscriptionFacts(active(ref), null, tenant, plan)
        return ref
    }

    fun change(
        ref: SubscriptionRef,
        change: Subscription.() -> Subscription,
    ): Subscription {
        val known = subscriptions.getValue(ref)
        subscriptions[ref] = known.copy(subscription = known.subscription.change())
        return subscriptions.getValue(ref).subscription
    }

    private fun active(ref: SubscriptionRef) =
        Subscription(ref, SubscriptionStatus.ACTIVE, ending = false, time.now() + MONTH)

    fun invoice(
        id: String,
        amount: Money,
        purchase: PurchaseId?,
        subscription: SubscriptionRef?,
        status: InvoiceStatus = InvoiceStatus.PAID,
    ): InvoiceRef {
        val ref = InvoiceRef(id)
        val paid = if (status == InvoiceStatus.PAID) amount else Money.FREE
        val until = subscription?.let { time.now() + MONTH }
        invoices[ref] =
            InvoiceFacts(ref, "V-1", paid, amount, status, null, null, time.now(), until, purchase, subscription)
        return ref
    }

    private fun ask() {
        asked()
        if (isAway) throw ProviderFailure("Away")
    }

    override fun purchase(
        tenant: TenantId,
        account: AccountRef,
        purchase: Purchase,
    ): CheckoutPage {
        ask()
        return CheckoutPage(
            CheckoutRef("cs_${purchase.id}"),
            URI("https://pay.example/${account.value}/${purchase.id}"),
        )
    }

    override fun plan(
        tenant: TenantId,
        plan: Plan,
        trial: Boolean,
        key: String,
    ): URI {
        ask()
        trials += trial
        return URI("https://pay.example/$tenant/$plan")
    }

    override fun open(tenant: TenantId): Account {
        ask()
        return Account(AccountRef("acct_${++opened}"), takesMoney = false)
    }

    override fun onboarding(account: AccountRef): URI = URI("https://pay.example/${account.value}").also { ask() }

    override fun read(account: AccountRef) = Account(account, takesMoney).also { ask() }

    override fun checkout(
        account: AccountRef,
        id: String,
    ) = checkouts.getValue(id).also { ask() }

    override fun subscription(
        account: AccountRef?,
        ref: SubscriptionRef,
    ) = subscriptions.getValue(ref).also { ask() }

    override fun invoice(
        account: AccountRef?,
        ref: InvoiceRef,
    ) = invoices.getValue(ref).also { ask() }

    override fun refunded(
        account: AccountRef,
        charge: String,
    ): RefundFacts? {
        ask()
        val payment = PaymentRef(charge).takeIf { charge.startsWith("pi_") } ?: return null
        return RefundFacts(payment, checkouts.values.find { it.payment == payment }?.purchase)
    }

    override fun paidInvoices(
        account: AccountRef,
        from: Instant,
        to: Instant,
    ) = invoices.values
        .filter { it.status == InvoiceStatus.PAID }
        .associate { it.ref to it.paid }
        .also { ask() }

    override fun refund(
        account: AccountRef,
        purchase: Purchase,
    ) {
        ask()
        refunded += purchase.id
    }

    override fun end(
        account: AccountRef?,
        ref: SubscriptionRef,
    ): Subscription {
        ask()
        return change(ref) { copy(ending = true) }
    }

    override fun stop(
        account: AccountRef?,
        ref: SubscriptionRef,
    ) {
        ask()
        stopped += ref
        change(ref) { copy(status = SubscriptionStatus.ENDED) }
    }

    override fun switch(
        ref: SubscriptionRef,
        plan: Plan,
    ): Subscription {
        ask()
        subscriptions[ref] = subscriptions.getValue(ref).copy(plan = plan)
        return subscriptions.getValue(ref).subscription
    }
}
