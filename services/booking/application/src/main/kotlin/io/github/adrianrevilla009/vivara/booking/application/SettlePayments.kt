package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.PaymentAnswer
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration

/**
 * The saga of a booking that costs credits (ADR 0013). The seat is taken first, then billing
 * is asked for the credits. Their answer makes the booking or gives the seat to the next in
 * line; without an answer in time the seat is given back, and so are credits taken later.
 */
class SettlePayments(
    private val work: Work,
    private val lists: ClassLists,
    private val bookings: Bookings,
    private val time: TimeSource,
    private val failed: (BookingId, RuntimeException) -> Unit,
) {
    /** Repeats and answers that come too late change nothing. */
    fun answer(
        tenant: TenantId,
        id: BookingId,
        answer: PaymentAnswer,
    ) {
        work.run<Unit>(tenant) {
            bookings.find(id)?.let { booking ->
                lists.change(tenant, booking.session) { it.settle(id, answer, time.now()) }
            }
        }
    }

    /**
     * Gives up on those who waited longer than [PATIENCE]. Whoever moved up from the waiting list
     * keeps the seat and billing is asked again: otherwise it would empty the list while it is away.
     * A booking that cannot be settled does not keep the others from it.
     */
    @Suppress("TooGenericExceptionCaught") // whatever it is, the others must not wait for it
    fun giveUp() {
        work.unpaidSince(time.now() - PATIENCE).forEach { (tenant, booking) ->
            try {
                answer(tenant, booking, PaymentAnswer.NONE_IN_TIME)
            } catch (failure: RuntimeException) {
                failed(booking, failure)
            }
        }
    }

    companion object {
        val PATIENCE: Duration = Duration.ofMinutes(2)
    }
}
