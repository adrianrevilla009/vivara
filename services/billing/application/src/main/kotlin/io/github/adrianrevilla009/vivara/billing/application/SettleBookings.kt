package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.BookingId
import io.github.adrianrevilla009.vivara.billing.domain.BookingPayment
import io.github.adrianrevilla009.vivara.billing.domain.BookingPaymentState
import io.github.adrianrevilla009.vivara.billing.domain.EntryKind
import io.github.adrianrevilla009.vivara.billing.domain.LotId
import io.github.adrianrevilla009.vivara.billing.domain.Wallet
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource

/**
 * The part of billing in the saga of a booking (ADR 0013). Requests may come twice and
 * in any order: each booking is paid at most once and paid back at most once.
 */
class SettleBookings(
    private val work: Work,
    private val payments: BookingPayments,
    private val books: Books,
    private val events: BillingEvents,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Takes the credits, or says that there are not enough. A repeated request gets the same answer. */
    fun pay(
        tenant: TenantId,
        booking: BookingId,
        person: ActorId,
        credits: Int,
    ) {
        work.run(tenant) {
            books.ledger.lock(tenant, person)
            val payment = payments.find(booking) ?: settle(booking, person, credits).also(payments::save)
            events.answered(tenant, payment, time.now())
        }
    }

    private fun settle(
        booking: BookingId,
        person: ActorId,
        credits: Int,
    ): BookingPayment {
        val now = time.now()
        val covered = books.memberships.of(person).any { it.coversEverything(now) }
        val posting = if (covered) null else Wallet(books.ledger.lots(person)).spend(credits, reasonOf(booking), now)
        posting?.let { books.ledger.post(person, it, now) }
        val state = if (covered || posting != null) BookingPaymentState.PAID else BookingPaymentState.DECLINED
        return BookingPayment(booking, person, state)
    }

    /** The booking needs its credits no more. Asked for before the payment, it keeps the payment from happening. */
    fun release(
        tenant: TenantId,
        booking: BookingId,
        person: ActorId,
    ) {
        work.run(tenant) {
            books.ledger.lock(tenant, person)
            if (payments.find(booking)?.state == BookingPaymentState.PAID) {
                val spent = books.ledger.entries(reasonOf(booking), EntryKind.SPEND)
                val now = time.now()
                val wallet = Wallet(books.ledger.lotsOf(spent))
                books.ledger.post(person, wallet.refund(spent, reasonOf(booking), now) { LotId(ids.next()) }, now)
            }
            payments.save(BookingPayment(booking, person, BookingPaymentState.CLOSED))
        }
    }

    private fun reasonOf(booking: BookingId) = "booking:$booking"
}
