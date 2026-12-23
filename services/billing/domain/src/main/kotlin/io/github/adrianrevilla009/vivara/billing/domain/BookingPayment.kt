package io.github.adrianrevilla009.vivara.billing.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId

enum class BookingPaymentState {
    PAID,

    /** Not enough credits. */
    DECLINED,

    /** The booking needs no credits any more. A late request to pay for it is declined. */
    CLOSED,
}

/** The credits of one booking: taken at most once and brought back at most once. */
data class BookingPayment(
    val booking: BookingId,
    val person: ActorId,
    val state: BookingPaymentState,
)
