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

    /** Gives up on those who waited longer than [PATIENCE]. */
    fun giveUp() {
        work.unpaidSince(time.now() - PATIENCE).forEach { (tenant, booking) ->
            answer(tenant, booking, PaymentAnswer.NONE_IN_TIME)
        }
    }

    companion object {
        val PATIENCE: Duration = Duration.ofMinutes(2)
    }
}
