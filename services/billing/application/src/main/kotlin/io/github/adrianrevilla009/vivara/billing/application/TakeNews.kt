package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.EntryKind
import io.github.adrianrevilla009.vivara.billing.domain.Invoice
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceStatus
import io.github.adrianrevilla009.vivara.billing.domain.Membership
import io.github.adrianrevilla009.vivara.billing.domain.Offer
import io.github.adrianrevilla009.vivara.billing.domain.PaymentRef
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseState
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionRef
import io.github.adrianrevilla009.vivara.billing.domain.Wallet
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource

enum class Subject { CHECKOUT, INVOICE, SUBSCRIPTION, ACCOUNT, CHARGE }

/** The provider says that something changed. What it is now is read from the provider. */
data class Message(
    val id: String,
    val subject: Subject,
    /** The id of what changed. */
    val about: String,
    /** The account of a tenant, or null for the platform itself. */
    val account: AccountRef?,
)

/**
 * Takes in what the payment provider reports. Every message may come twice, late or in
 * the wrong order: each one only leads to a look at the present state, and what follows
 * from it (credits, a plan) can happen once.
 */
@Suppress("LongParameterList") // the ports of the use case
class TakeNews(
    private val work: Work,
    private val news: News,
    private val accounts: Accounts,
    private val books: Books,
    private val facts: Facts,
    private val payouts: PayoutAccounts,
    private val platform: TakePlanNews,
    private val time: TimeSource,
) {
    /** Fails when the provider cannot be asked; then it sends the message again. */
    fun take(message: Message) {
        val account = message.account
        if (account == null) {
            platform.take(message)
            return
        }
        // An account that is not ours any more, or never was.
        val tenant = accounts.ownerOf(account) ?: return
        once(tenant, message) {
            when (message.subject) {
                Subject.ACCOUNT -> accounts.save(payouts.read(account))
                Subject.CHECKOUT -> checkout(facts.checkout(account, message.about))
                Subject.CHARGE -> facts.refunded(account, message.about)?.let { refund(tenant, it) }
                Subject.SUBSCRIPTION -> membership(facts.subscription(account, SubscriptionRef(message.about)))
                Subject.INVOICE -> invoice(tenant, account, InvoiceRef(message.about))
            }
        }
    }

    /** One message of a tenant after another, so that the last one to look also is the last one to write. */
    private fun once(
        tenant: TenantId,
        message: Message,
        then: () -> Unit,
    ) {
        work.withProvider(tenant) { if (news.isNew(message.id)) then() }
    }

    private fun refund(
        tenant: TenantId,
        now: RefundFacts,
    ) {
        // The mark finds it even when the news of the payment has not come yet.
        val purchase = now.purchase?.let(books.purchases::find) ?: books.purchases.paidWith(now.payment)
        purchase?.let { refunded(tenant, it) }
    }

    private fun checkout(now: CheckoutFacts) {
        val purchase = now.purchase?.let(books.purchases::find) ?: return
        when {
            now.isPaid -> books.purchases.save(purchase.paid(now.payment))
            now.isExpired -> books.purchases.save(purchase.expired())
        }
    }

    private fun membership(now: SubscriptionFacts): Membership? {
        val purchase = now.purchase?.let(books.purchases::find)
        val offer = purchase?.offer as? Offer.Membership ?: return null
        val known = books.memberships.find(purchase.id)?.copy(subscription = now.subscription)
        val membership =
            known ?: Membership(
                purchase.id,
                purchase.person,
                purchase.name,
                offer.monthlyCredits,
                now.subscription,
                paidUntil = null,
            )
        return membership.also(books.memberships::save)
    }

    /** Only a paid invoice brings credits, and each one brings them once. Call it inside [Work.withProvider]. */
    fun invoice(
        tenant: TenantId,
        account: AccountRef,
        ref: InvoiceRef,
    ) {
        val now = facts.invoice(account, ref)
        invoice(tenant, account, now, now.subscription?.let { facts.subscription(account, it) })
    }

    private fun invoice(
        tenant: TenantId,
        account: AccountRef,
        now: InvoiceFacts,
        subscription: SubscriptionFacts?,
    ) {
        val purchase = (now.purchase ?: subscription?.purchase)?.let(books.purchases::find) ?: return
        val isPaid = now.status == InvoiceStatus.PAID
        val membership = subscription?.let(::membership)
        val credits =
            when (val offer = purchase.offer) {
                // The news of the payment may come after that of paying it back.
                is Offer.Pack -> if (purchase.state == PurchaseState.REFUNDED) 0 else offer.credits

                is Offer.Membership -> offer.monthlyCredits ?: 0
            }
        books.invoices.save(now.toInvoice(purchase.person), credits, purchase.id)
        if (isPaid) {
            books.purchases.save(purchase.paid(paymentOf(account, purchase)))
            membership?.let { books.memberships.save(it.paid(now.periodEnd)) }
            grant(tenant, purchase, now, credits)
        }
    }

    /** Without it nothing can be paid back, and the news of the page may be lost. */
    private fun paymentOf(
        account: AccountRef,
        purchase: Purchase,
    ): PaymentRef? =
        purchase.payment
            ?: purchase.checkout
                ?.takeIf { purchase.offer is Offer.Pack }
                ?.let { facts.checkout(account, it.value).payment }

    private fun grant(
        tenant: TenantId,
        purchase: Purchase,
        invoice: InvoiceFacts,
        credits: Int,
    ) {
        books.ledger.lock(tenant, purchase.person)
        val reason = reasonOf(invoice.ref)
        if (credits == 0 || books.ledger.entries(reason, EntryKind.GRANT).isNotEmpty()) return
        val at = time.now()
        val expiry =
            when (val offer = purchase.offer) {
                is Offer.Pack -> offer.expiry(at)
                is Offer.Membership -> invoice.periodEnd
            }
        books.ledger.post(purchase.person, Wallet.grant(lotOf(invoice.ref), credits, expiry, reason), at)
    }

    /** The money went back, so what is left of the credits goes too. */
    fun refunded(
        tenant: TenantId,
        purchase: Purchase,
    ) {
        // Credits that came back since then, from a class that was cancelled, stay.
        if (purchase.state == PurchaseState.REFUNDED) return
        books.purchases.save(purchase.refunded())
        books.ledger.lock(tenant, purchase.person)
        val wallet = Wallet(books.ledger.lots(purchase.person))
        books.invoices.ofPurchase(purchase.id).forEach { invoice ->
            books.ledger.post(
                purchase.person,
                wallet.revoke(lotOf(invoice), "refund:${purchase.id}"),
                time.now(),
            )
        }
    }
}

internal fun reasonOf(invoice: InvoiceRef) = "invoice:${invoice.value}"

internal fun InvoiceFacts.toInvoice(person: ActorId?) =
    Invoice(ref, person, number, if (status == InvoiceStatus.PAID) paid else due, status, page, pdf, issuedAt)
