package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import com.stripe.param.InvoiceListParams
import io.github.adrianrevilla009.vivara.billing.application.CheckoutFacts
import io.github.adrianrevilla009.vivara.billing.application.Facts
import io.github.adrianrevilla009.vivara.billing.application.InvoiceFacts
import io.github.adrianrevilla009.vivara.billing.application.RefundFacts
import io.github.adrianrevilla009.vivara.billing.application.SubscriptionFacts
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceStatus
import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.PaymentRef
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.billing.domain.Subscription
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionRef
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.UUID
import com.stripe.model.Invoice as StripeInvoice
import com.stripe.model.Subscription as StripeSubscription

/** Reads what Stripe knows now. */
@Component
class StripeFacts(
    private val stripe: Stripe,
) : Facts {
    override fun checkout(
        account: AccountRef,
        id: String,
    ): CheckoutFacts {
        val session = stripe.ask(account) { checkout().sessions().retrieve(id, it) }
        return CheckoutFacts(
            session.metadata.purchase(),
            isPaid = session.paymentStatus == "paid",
            isExpired = session.status == "expired",
            session.paymentIntent?.let(::PaymentRef),
        )
    }

    override fun subscription(
        account: AccountRef?,
        ref: SubscriptionRef,
    ): SubscriptionFacts {
        val subscription = stripe.ask(account) { subscriptions().retrieve(ref.value, it) }
        val marks = subscription.metadata
        return SubscriptionFacts(
            subscription.toDomain(),
            marks.purchase(),
            marks[Marks.TENANT]?.let(TenantId::parse),
            marks[Marks.PLAN]?.let(Plan::valueOf),
        )
    }

    override fun invoice(
        account: AccountRef?,
        ref: InvoiceRef,
    ): InvoiceFacts {
        val invoice = stripe.ask(account) { invoices().retrieve(ref.value, it) }
        return InvoiceFacts(
            ref,
            invoice.number,
            Money(invoice.amountPaid),
            Money(invoice.amountDue),
            invoice.state(),
            invoice.hostedInvoiceUrl,
            invoice.invoicePdf,
            Instant.ofEpochSecond(invoice.created),
            invoice.lines
                ?.data
                ?.maxOfOrNull { it.period.end }
                ?.let(Instant::ofEpochSecond),
            invoice.metadata?.purchase(),
            invoice.parent
                ?.subscriptionDetails
                ?.subscription
                ?.let(::SubscriptionRef),
        )
    }

    private fun StripeInvoice.state() =
        when (status) {
            "paid" -> InvoiceStatus.PAID
            "void", "uncollectible" -> InvoiceStatus.VOID
            else -> InvoiceStatus.OPEN
        }

    override fun refunded(
        account: AccountRef,
        charge: String,
    ): RefundFacts? {
        val now = stripe.ask(account) { charges().retrieve(charge, it) }
        return now.paymentIntent?.takeIf { now.refunded == true }?.let { payment ->
            val marks = stripe.ask(account) { paymentIntents().retrieve(payment, it) }.metadata
            RefundFacts(PaymentRef(payment), marks?.purchase())
        }
    }

    override fun paidInvoices(
        account: AccountRef,
        from: Instant,
        to: Instant,
    ): Map<InvoiceRef, Money> {
        val created =
            InvoiceListParams.Created
                .builder()
                .setGte(from.nextSecond())
                .setLt(to.nextSecond())
                .build()
        val found = linkedMapOf<InvoiceRef, Money>()
        var last: String? = null
        do {
            val params =
                InvoiceListParams
                    .builder()
                    .setStatus(InvoiceListParams.Status.PAID)
                    .setCreated(created)
                    .setLimit(PAGE)
            last?.let(params::setStartingAfter)
            val page = stripe.ask(account) { invoices().list(params.build(), it) }
            page.data.associateTo(found) { InvoiceRef(it.id) to Money(it.amountPaid) }
            last = page.data.lastOrNull()?.id
        } while (page.hasMore == true)
        return found
    }

    /** Stripe counts whole seconds. Rounded down, a period until now would miss what was just paid. */
    private fun Instant.nextSecond() = if (nano == 0) epochSecond else epochSecond + 1

    private fun Map<String, String>.purchase() = get(Marks.PURCHASE)?.let { PurchaseId(UUID.fromString(it)) }

    private companion object {
        const val PAGE = 100L
    }
}

internal fun StripeSubscription.toDomain() =
    Subscription(
        SubscriptionRef(id),
        when (status) {
            "active", "trialing" -> SubscriptionStatus.ACTIVE

            "past_due" -> SubscriptionStatus.PAST_DUE

            // Never paid, or given up: nothing is in force. Should it be paid after all, it becomes active.
            else -> SubscriptionStatus.ENDED
        },
        ending = cancelAtPeriodEnd == true || cancelAt != null,
        items?.data?.maxOfOrNull { it.currentPeriodEnd }?.let(Instant::ofEpochSecond),
    )
