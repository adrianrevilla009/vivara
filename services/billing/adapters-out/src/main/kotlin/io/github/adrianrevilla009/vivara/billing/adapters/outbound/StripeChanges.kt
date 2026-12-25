package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import com.stripe.param.PriceCreateParams
import com.stripe.param.RefundCreateParams
import com.stripe.param.SubscriptionUpdateParams
import io.github.adrianrevilla009.vivara.billing.application.Changes
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.Subscription
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionRef
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

@Component
class StripeChanges(
    private val stripe: Stripe,
) : Changes {
    override fun refund(
        account: AccountRef,
        purchase: Purchase,
    ) {
        val params =
            RefundCreateParams
                .builder()
                .setPaymentIntent(checkNotNull(purchase.payment).value)
                // The platform does not keep its share of a sale that did not happen.
                .setRefundApplicationFee(true)
                .build()
        try {
            stripe.ask(account, "refund:${purchase.id}") { refunds().create(params, it) }
        } catch (refusal: StripeRefusal) {
            // Paid back in the dashboard of Stripe before.
            if (refusal.code != "charge_already_refunded") throw refusal
        }
    }

    override fun end(
        account: AccountRef?,
        ref: SubscriptionRef,
    ): Subscription {
        val params = SubscriptionUpdateParams.builder().setCancelAtPeriodEnd(true).build()
        return stripe.ask(account) { subscriptions().update(ref.value, params, it) }.toDomain()
    }

    override fun stop(
        account: AccountRef?,
        ref: SubscriptionRef,
    ) {
        LOG.info("The subscription {} is stopped before its time", ref.value)
        try {
            stripe.ask(account) { subscriptions().cancel(ref.value, it) }
        } catch (refusal: StripeRefusal) {
            if (refusal.code != "resource_missing") throw refusal // over already
        }
    }

    override fun switch(
        ref: SubscriptionRef,
        plan: Plan,
    ): Subscription {
        val item =
            stripe
                .ask { subscriptions().retrieve(ref.value, it) }
                .items.data
                .first()
        val price = stripe.ask(key = "price:$plan:${plan.price.cents}") { prices().create(monthly(plan), it) }
        val params =
            SubscriptionUpdateParams
                .builder()
                .addItem(
                    SubscriptionUpdateParams.Item
                        .builder()
                        .setId(item.id)
                        .setPrice(price.id)
                        .build(),
                ).setProrationBehavior(SubscriptionUpdateParams.ProrationBehavior.CREATE_PRORATIONS)
                // Who chooses a plan wants to stay.
                .setCancelAtPeriodEnd(false)
                .putMetadata(Marks.PLAN, plan.name)
                .build()
        return stripe.ask { subscriptions().update(ref.value, params, it) }.toDomain()
    }

    private fun monthly(plan: Plan): PriceCreateParams {
        val product =
            PriceCreateParams.ProductData
                .builder()
                .setName(plan.title)
                .build()
        val everyMonth =
            PriceCreateParams.Recurring
                .builder()
                .setInterval(PriceCreateParams.Recurring.Interval.MONTH)
                .build()
        return PriceCreateParams
            .builder()
            .setCurrency(Money.CURRENCY)
            .setUnitAmount(plan.price.cents)
            .setRecurring(everyMonth)
            .setProductData(product)
            .build()
    }

    private companion object {
        val LOG: Logger = LoggerFactory.getLogger(StripeChanges::class.java)
    }
}
