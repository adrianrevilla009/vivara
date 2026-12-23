package io.github.adrianrevilla009.vivara.billing.domain

import java.util.UUID

@JvmInline
value class ProductId(
    val value: UUID,
) {
    override fun toString() = value.toString()
}

@JvmInline
value class PurchaseId(
    val value: UUID,
) {
    override fun toString() = value.toString()
}

@JvmInline
value class BookingId(
    val value: UUID,
) {
    override fun toString() = value.toString()
}

/** A group of credits that came together and expire together. */
@JvmInline
value class LotId(
    val value: UUID,
) {
    override fun toString() = value.toString()
}

/** The account of a tenant with the payment provider. */
@JvmInline
value class AccountRef(
    val value: String,
)

@JvmInline
value class SubscriptionRef(
    val value: String,
)

@JvmInline
value class InvoiceRef(
    val value: String,
)

@JvmInline
value class PaymentRef(
    val value: String,
)

@JvmInline
value class CheckoutRef(
    val value: String,
)
