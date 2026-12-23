package io.github.adrianrevilla009.vivara.billing.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Duration
import java.time.Instant

@JvmInline
value class ProductName(
    val value: String,
) {
    init {
        require(value == value.trim() && value.length in 1..MAX_LENGTH) { "A name has 1 to $MAX_LENGTH characters" }
    }

    override fun toString() = value

    companion object {
        const val MAX_LENGTH = 80
    }
}

/** What a person gets for the money. */
sealed interface Offer {
    /** Credits once, to use within some days. One credit is a drop-in. */
    data class Pack(
        val credits: Int,
        val validDays: Int,
    ) : Offer {
        init {
            require(credits in CREDITS) { "A pack has $CREDITS credits" }
            require(validDays in VALID_DAYS) { "Credits are valid for $VALID_DAYS days" }
        }

        fun expiry(paidAt: Instant): Instant = paidAt + Duration.ofDays(validDays.toLong())
    }

    /** Every month new credits, or as many classes as one likes when [monthlyCredits] is null. */
    data class Membership(
        val monthlyCredits: Int?,
    ) : Offer {
        init {
            require(monthlyCredits == null || monthlyCredits in CREDITS) { "A month has $CREDITS credits" }
        }
    }

    companion object {
        val CREDITS = 1..500
        val VALID_DAYS = 1..730
    }
}

data class Product(
    val id: ProductId,
    val name: ProductName,
    val price: Money,
    val offer: Offer,
    /** Sold no more; who has it keeps it. */
    val archived: Boolean = false,
) {
    init {
        require(price in LEAST..MOST) { "A price is between ${LEAST.cents} and ${MOST.cents} cents" }
    }

    companion object {
        /** The payment provider refuses less than half a euro. */
        val LEAST = Money(50)
        val MOST = Money(1_000_000)
    }
}

enum class PurchaseState {
    /** At the checkout page. */
    OPEN,
    PAID,

    /** Never paid. */
    EXPIRED,
    REFUNDED,
}

/** Somebody buys a product. It keeps what was agreed, whatever becomes of the product. */
data class Purchase(
    val id: PurchaseId,
    val person: ActorId,
    val name: ProductName,
    val price: Money,
    val offer: Offer,
    val at: Instant,
    val state: PurchaseState = PurchaseState.OPEN,
    val payment: PaymentRef? = null,
    /** The page on which it is paid. */
    val checkout: CheckoutRef? = null,
) {
    /** News may come in any order and twice; a refund is the last word. */
    fun paid(by: PaymentRef?): Purchase =
        if (state == PurchaseState.REFUNDED) {
            this
        } else {
            copy(state = PurchaseState.PAID, payment = by ?: payment)
        }

    fun expired(): Purchase = if (state == PurchaseState.OPEN) copy(state = PurchaseState.EXPIRED) else this

    fun refunded(): Purchase = copy(state = PurchaseState.REFUNDED)

    /** A pack that was paid can be paid back. A membership is ended instead. */
    val isRefundable get() = state == PurchaseState.PAID && offer is Offer.Pack && payment != null
}
