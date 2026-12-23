package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.Difference
import io.github.adrianrevilla009.vivara.billing.domain.Finding
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.billing.domain.reconcile
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.map
import java.time.Instant
import java.util.Optional

data class Report(
    /** Paid invoices the provider knows in the period. */
    val invoices: Int,
    val cents: Long,
    /** What the books lacked and have now. */
    val repaired: Int,
    /** What still differs. */
    val findings: List<Finding>,
)

/** What the tenant was paid: the list, paying back, and whether the books agree with the provider. */
@Suppress("LongParameterList") // the ports of the use case
class CheckBooks(
    private val work: Work,
    private val accounts: Accounts,
    private val books: Books,
    private val facts: Facts,
    private val changes: Changes,
    private val take: TakeNews,
    private val trail: Trail,
) {
    fun purchases(
        context: RequestContext,
        before: PurchaseId?,
        limit: Int,
    ): Outcome<Refusal, List<Purchase>> =
        context.ifMay(BILLING_MANAGE) {
            work.run(context.tenantId) { Outcome.success(books.purchases.newest(before, limit)) }
        }

    /** Pays everything back and takes away the credits that are left. */
    fun refund(
        context: RequestContext,
        id: PurchaseId,
    ): Outcome<Refusal, Unit> =
        context.ifMay(BILLING_MANAGE) {
            work
                .run(context.tenantId) {
                    val purchase = books.purchases.find(id)
                    when {
                        purchase == null -> refused(Refusal.NOT_FOUND)
                        !purchase.isRefundable -> refused(Refusal.NOT_REFUNDABLE)
                        else -> Outcome.success(purchase to checkNotNull(accounts.current()))
                    }
                }.flatMap { (purchase, account) ->
                    // Should this process end here, the provider's own message does the rest.
                    providing { changes.refund(account.ref, purchase) }.map {
                        work.run(context.tenantId) {
                            take.refunded(context.tenantId, checkNotNull(books.purchases.find(id)))
                            val details = mapOf("cents" to "${purchase.price.cents}")
                            trail.record(
                                context.tenantId,
                                context.actor,
                                "purchase.refunded",
                                "purchase" to "$id",
                                details,
                            )
                        }
                    }
                }
        }

    /** Compares a period with the provider. Paid invoices whose message never came are taken in. */
    fun reconcile(
        context: RequestContext,
        from: Instant,
        to: Instant,
    ): Outcome<Refusal, Report> =
        context.ifMay(BILLING_MANAGE) {
            val account = work.run(context.tenantId) { Optional.ofNullable(accounts.current()) }.orElse(null)
            if (account == null) {
                refused(Refusal.CANNOT_SELL)
            } else {
                providing { compare(context, account.ref, from, to) }
            }
        }

    private fun compare(
        context: RequestContext,
        account: AccountRef,
        from: Instant,
        to: Instant,
    ): Report {
        val paid = facts.paidInvoices(account, from, to)

        fun findings() = work.run(context.tenantId) { reconcile(paid, books.invoices.booked(from, to)) }
        val before = findings()
        before.filter { it.difference == Difference.MISSING_HERE }.forEach { finding ->
            val invoice = facts.invoice(account, finding.invoice)
            val subscription = invoice.subscription?.let { facts.subscription(account, it) }
            work.run(context.tenantId) { take.invoice(context.tenantId, invoice, subscription) }
        }
        val after = findings()
        return Report(paid.size, paid.values.sumOf { it.cents }, before.size - after.size, after)
    }
}
