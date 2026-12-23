package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.Invoice
import io.github.adrianrevilla009.vivara.billing.domain.Lot
import io.github.adrianrevilla009.vivara.billing.domain.LotId
import io.github.adrianrevilla009.vivara.billing.domain.Membership
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.billing.domain.Wallet
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration

data class Credits(
    val balance: Int,
    /** An unlimited membership is paid, so classes cost nothing. */
    val unlimited: Boolean,
    val lots: List<Lot>,
    val lines: List<Line>,
)

/** What people have to spend, and where it came from. */
@Suppress("LongParameterList") // the ports of the use case
class KeepCredits(
    private val work: Work,
    private val log: CommandLog,
    private val books: Books,
    private val accounts: Accounts,
    private val changes: Changes,
    private val trail: Trail,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun mine(context: RequestContext): Credits = work.run(context.tenantId) { creditsOf(context.person) }

    fun of(
        context: RequestContext,
        person: ActorId,
    ): Outcome<Refusal, Credits> =
        context.ifMay(CREDITS_MANAGE) { work.run(context.tenantId) { Outcome.success(creditsOf(person)) } }

    private fun creditsOf(person: ActorId): Credits {
        val now = time.now()
        val open = books.ledger.lots(person).filter { it.isOpen(now) }
        return Credits(
            balance = Wallet(open).balance(now),
            unlimited = books.memberships.of(person).any { it.coversEverything(now) },
            lots = open,
            lines = books.ledger.newest(person, MOST_LINES),
        )
    }

    /** Staff give credits, for cash at the desk or as a gift. */
    fun give(
        context: RequestContext,
        key: IdempotencyKey,
        person: ActorId,
        credits: Int,
        validDays: Int,
    ): Outcome<Refusal, Unit> =
        context.ifMay(CREDITS_MANAGE) {
            work
                .run(context.tenantId) {
                    log.once(
                        context.tenantId,
                        key,
                        Fingerprint.of(context.actor, "give-credits", "$person", "$credits", "$validDays"),
                    ) {
                        val now = time.now()
                        val lot = LotId(ids.next())
                        val expiry = now + Duration.ofDays(validDays.toLong())
                        books.ledger.lock(context.tenantId, person)
                        books.ledger.post(person, Wallet.grant(lot, credits, expiry, "staff:${context.person}"), now)
                        val details = mapOf("credits" to "$credits", "validDays" to "$validDays")
                        trail.record(
                            context.tenantId,
                            context.actor,
                            "credits.given",
                            "person" to "$person",
                            details,
                        )
                        Outcome.success("$lot")
                    }
                }.map { }
        }

    fun memberships(context: RequestContext): List<Membership> =
        work.run(context.tenantId) { books.memberships.of(context.person) }

    fun invoices(context: RequestContext): List<Invoice> =
        work.run(context.tenantId) { books.invoices.of(context.person, MOST_LINES) }

    /** The membership ends with the month that is paid. */
    fun end(
        context: RequestContext,
        id: PurchaseId,
    ): Outcome<Refusal, Unit> =
        work
            .run(context.tenantId) {
                val mine = books.memberships.find(id)?.takeIf { it.person == context.person && it.canEnd() }
                mine?.let { Outcome.success(it to checkNotNull(accounts.current())) } ?: refused(Refusal.NOT_FOUND)
            }.flatMap { (membership, account) ->
                providing { changes.end(account.ref, membership.subscription.ref) }.map { ended ->
                    work.run(context.tenantId) {
                        books.memberships.find(id)?.let { books.memberships.save(it.copy(subscription = ended)) }
                        trail.record(
                            context.tenantId,
                            context.actor,
                            "membership.ended",
                            "purchase" to "$id",
                            emptyMap(),
                        )
                    }
                }
            }

    /** Somebody left the tenant: nobody goes on paying for a place they cannot enter. Fails when the provider does. */
    fun left(
        tenant: TenantId,
        person: ActorId,
    ) {
        val open = work.run(tenant) { books.memberships.of(person).filter { it.canEnd() } }
        open.forEach { membership ->
            val account = work.run(tenant) { checkNotNull(accounts.current()) }
            val ended = changes.end(account.ref, membership.subscription.ref)
            work.run(tenant) { books.memberships.save(membership.copy(subscription = ended)) }
        }
    }

    private fun Membership.canEnd() = subscription.status != SubscriptionStatus.ENDED && !subscription.ending

    /** Writes off credits whose time ran out. */
    fun expire() {
        work.withExpiredCredits(time.now()).forEach { (tenant, person) ->
            work.run(tenant) {
                books.ledger.lock(tenant, person)
                val now = time.now()
                books.ledger.post(person, Wallet(books.ledger.lots(person)).expire(now), now)
            }
        }
    }

    private companion object {
        const val MOST_LINES = 50
    }
}
