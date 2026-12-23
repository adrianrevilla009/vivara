package io.github.adrianrevilla009.vivara.billing.domain

enum class Difference {
    /** Paid at the provider and unknown here. */
    MISSING_HERE,

    /** Paid here and unknown to the provider. */
    MISSING_THERE,
    AMOUNT,

    /** Paid, but the credits in the ledger are not those that were bought. */
    CREDITS,
}

data class Finding(
    val invoice: InvoiceRef,
    val difference: Difference,
)

/** A paid invoice in our books, with the credits it should have brought and those it did. */
data class Booked(
    val invoice: InvoiceRef,
    val amount: Money,
    val creditsBought: Int,
    val creditsGranted: Int,
)

/** Compares what the provider was paid with our books; an empty list means that they agree. */
fun reconcile(
    provider: Map<InvoiceRef, Money>,
    books: List<Booked>,
): List<Finding> {
    val ours = books.associateBy { it.invoice }
    val missingHere = (provider.keys - ours.keys).map { Finding(it, Difference.MISSING_HERE) }
    val wrong =
        books.mapNotNull { booked ->
            val paid = provider[booked.invoice]
            when {
                paid == null -> Difference.MISSING_THERE
                paid != booked.amount -> Difference.AMOUNT
                booked.creditsBought != booked.creditsGranted -> Difference.CREDITS
                else -> null
            }?.let { Finding(booked.invoice, it) }
        }
    return missingHere + wrong
}
