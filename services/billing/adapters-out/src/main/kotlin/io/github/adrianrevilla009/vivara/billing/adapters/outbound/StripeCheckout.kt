package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import com.stripe.param.checkout.SessionCreateParams
import com.stripe.param.checkout.SessionCreateParams.InvoiceCreation
import com.stripe.param.checkout.SessionCreateParams.LineItem
import com.stripe.param.checkout.SessionCreateParams.Mode
import com.stripe.param.checkout.SessionCreateParams.PaymentIntentData
import com.stripe.param.checkout.SessionCreateParams.SubscriptionData
import io.github.adrianrevilla009.vivara.billing.application.Checkout
import io.github.adrianrevilla009.vivara.billing.application.CheckoutPage
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.CheckoutRef
import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.Offer
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.stereotype.Component
import java.net.URI

/**
 * Hosted Checkout. What tenants sell is charged on their own account ("direct charges"),
 * with a share for the platform. Every purchase gets an invoice, because paid invoices
 * are what brings credits.
 */
@Component
class StripeCheckout(
    private val stripe: Stripe,
    private val properties: StripeProperties,
) : Checkout {
    override fun purchase(
        tenant: TenantId,
        account: AccountRef,
        purchase: Purchase,
    ): CheckoutPage {
        val isMonthly = purchase.offer is Offer.Membership
        val params =
            page(if (isMonthly) Mode.SUBSCRIPTION else Mode.PAYMENT, "/shop")
                .addLineItem(item(purchase.name.value, purchase.price, isMonthly))
                .putMetadata(Marks.PURCHASE, "${purchase.id}")
        if (isMonthly) {
            params.setSubscriptionData(
                SubscriptionData
                    .builder()
                    .setApplicationFeePercent(properties.feePercent.toBigDecimal())
                    .putMetadata(Marks.PURCHASE, "${purchase.id}")
                    .build(),
            )
        } else {
            val marks = mapOf(Marks.PURCHASE to "${purchase.id}")
            val invoice =
                InvoiceCreation.InvoiceData
                    .builder()
                    .putAllMetadata(marks)
                    .build()
            params
                .setInvoiceCreation(
                    InvoiceCreation
                        .builder()
                        .setEnabled(true)
                        .setInvoiceData(invoice)
                        .build(),
                ).setPaymentIntentData(
                    PaymentIntentData
                        .builder()
                        .putAllMetadata(marks)
                        .setApplicationFeeAmount(purchase.price.percent(properties.feePercent).cents)
                        .build(),
                )
        }
        return open(params, account, "purchase:${purchase.id}")
    }

    override fun plan(
        tenant: TenantId,
        plan: Plan,
        trial: Boolean,
        key: String,
    ): URI {
        val subscription =
            SubscriptionData
                .builder()
                .putMetadata(Marks.TENANT, "$tenant")
                .putMetadata(Marks.PLAN, plan.name)
        if (trial) subscription.setTrialPeriodDays(Plan.TRIAL_DAYS.toLong())
        val params =
            page(Mode.SUBSCRIPTION, "/billing")
                .addLineItem(item(plan.title, plan.price, isMonthly = true))
                .setSubscriptionData(subscription.build())
        return open(params, null, "plan:$key").url
    }

    private fun open(
        params: SessionCreateParams.Builder,
        account: AccountRef?,
        key: String,
    ): CheckoutPage {
        val session = stripe.ask(account, key) { checkout().sessions().create(params.build(), it) }
        return CheckoutPage(CheckoutRef(session.id), URI(session.url))
    }

    private fun page(
        mode: Mode,
        back: String,
    ) = SessionCreateParams
        .builder()
        .setMode(mode)
        .setSuccessUrl("${properties.appUrl}$back?paid=yes")
        .setCancelUrl("${properties.appUrl}$back?paid=no")

    private fun item(
        name: String,
        price: Money,
        isMonthly: Boolean,
    ): LineItem {
        val product =
            LineItem.PriceData.ProductData
                .builder()
                .setName(name)
                .build()
        val data =
            LineItem.PriceData
                .builder()
                .setCurrency(Money.CURRENCY)
                .setUnitAmount(price.cents)
                .setProductData(product)
        if (isMonthly) {
            data.setRecurring(
                LineItem.PriceData.Recurring
                    .builder()
                    .setInterval(LineItem.PriceData.Recurring.Interval.MONTH)
                    .build(),
            )
        }
        return LineItem
            .builder()
            .setQuantity(1)
            .setPriceData(data.build())
            .build()
    }
}

/** What people read on the pages and invoices of Stripe. */
internal val Plan.title get() = "Vivara " + name.lowercase().replaceFirstChar { it.uppercase() }
