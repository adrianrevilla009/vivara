package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.Booked
import io.github.adrianrevilla009.vivara.billing.domain.BookingId
import io.github.adrianrevilla009.vivara.billing.domain.BookingPayment
import io.github.adrianrevilla009.vivara.billing.domain.Entry
import io.github.adrianrevilla009.vivara.billing.domain.EntryKind
import io.github.adrianrevilla009.vivara.billing.domain.Invoice
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceStatus
import io.github.adrianrevilla009.vivara.billing.domain.Lot
import io.github.adrianrevilla009.vivara.billing.domain.LotId
import io.github.adrianrevilla009.vivara.billing.domain.Membership
import io.github.adrianrevilla009.vivara.billing.domain.PaymentRef
import io.github.adrianrevilla009.vivara.billing.domain.Posting
import io.github.adrianrevilla009.vivara.billing.domain.Product
import io.github.adrianrevilla009.vivara.billing.domain.ProductId
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseState
import io.github.adrianrevilla009.vivara.billing.domain.TenantPlan
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import java.time.Instant
import java.util.UUID

/** One tenant in memory, with the use cases on top and a provider that does what it is told. */
class Desk {
    val time = SteppableTimeSource(Instant.parse("2026-06-01T10:00:00Z"))
    val tenant = TenantId.new()
    val answers = mutableListOf<BookingPayment>()
    val plansInForce = mutableListOf<TenantPlan>()
    val trail = mutableListOf<String>()
    val products = linkedMapOf<ProductId, Product>()
    val purchases = linkedMapOf<PurchaseId, Purchase>()
    val memberships = linkedMapOf<PurchaseId, Membership>()
    val invoices = linkedMapOf<InvoiceRef, Triple<Invoice, Int, PurchaseId?>>()
    val lines = mutableListOf<Pair<ActorId, Line>>()
    val lots = linkedMapOf<LotId, Pair<ActorId, Instant?>>()
    var account: Account? = null
    var plan: TenantPlan? = null
    private val taken = mutableSetOf<String>()
    private val payments = mutableMapOf<BookingId, BookingPayment>()
    private var inWork = false
    private var isTurn = false
    private var keys = 0

    val provider = MemoryProvider(time) { check(!inWork || isTurn) { "The provider is asked inside a transaction" } }

    private val work =
        object : Work {
            override fun <T : Any> run(
                tenant: TenantId,
                work: () -> T,
            ): T {
                check(!inWork) { "No transaction in a transaction" }
                inWork = true
                val before = taken.toSet()
                return runCatching(work)
                    .onFailure { taken.retainAll(before) }
                    .also { inWork = false }
                    .getOrThrow()
            }

            override fun <T : Any> withProvider(
                tenant: TenantId,
                work: () -> T,
            ): T {
                isTurn = true
                return try {
                    run(tenant, work)
                } finally {
                    isTurn = false
                }
            }

            override fun withExpiredCredits(now: Instant) =
                lots.filter { (id, lot) -> lot.second?.let { it <= now } == true && left(id) > 0 }.values.map {
                    tenant to it.first
                }
        }
    private val done = mutableMapOf<IdempotencyKey, Pair<Fingerprint, String>>()
    private val log =
        CommandLog { _, key, fingerprint, command ->
            check(inWork)
            val known = done[key]
            when {
                known == null -> command().also { it.getOrNull()?.let { id -> done[key] = fingerprint to id } }
                known.first == fingerprint -> Outcome.success(known.second)
                else -> refused(Refusal.KEY_REUSED)
            }
        }
    private val accounts =
        object : Accounts {
            override fun current() = account

            override fun save(account: Account) {
                this@Desk.account = account
            }

            override fun ownerOf(ref: AccountRef) = tenant.takeIf { account?.ref == ref }
        }
    private val books = Books(MemoryPurchases(), MemoryMemberships(), MemoryLedger(), MemoryInvoices())
    private val plans =
        object : TenantPlans {
            override fun current() = plan

            override fun save(plan: TenantPlan) {
                this@Desk.plan = plan
            }
        }
    private val events =
        object : BillingEvents {
            override fun answered(
                tenant: TenantId,
                payment: BookingPayment,
                at: Instant,
            ) {
                answers += payment
            }

            override fun planChanged(
                tenant: TenantId,
                plan: TenantPlan,
                at: Instant,
            ) {
                plansInForce += plan
            }
        }
    private val record = Trail { _, _, action, _, _ -> trail += action }

    val sell = SellProducts(work, log, MemoryProducts(), accounts, books, provider, record, time)
    val credits = KeepCredits(work, log, books, accounts, provider, record, time)
    val bookings =
        SettleBookings(
            work,
            object : BookingPayments {
                override fun find(booking: BookingId) = payments[booking]

                override fun save(payment: BookingPayment) {
                    payments[payment.booking] = payment
                }
            },
            books,
            events,
            time,
        )
    private val messages = News { taken.add(it) }
    private val planNews = TakePlanNews(work, messages, plans, books.invoices, provider, provider, events, time)
    val news = TakeNews(work, messages, accounts, books, provider, provider, planNews, time)
    val payouts =
        RunAccount(work, accounts, plans, books.invoices, provider, provider, provider, events, record, time)
    val end = EndMemberships(work, accounts, books.memberships, provider)
    val office = CheckBooks(work, accounts, books, provider, provider, news, record)

    fun key() = IdempotencyKey("key-%04d".format(keys++))

    val owner = person(setOf(BILLING_MANAGE, CREDITS_MANAGE))

    fun person(permissions: Set<Permission> = emptySet()): RequestContext =
        RequestContext(tenant, Actor.User(ActorId(UUID.randomUUID())), permissions)

    fun left(lot: LotId) = lines.filter { it.second.entry.lot == lot }.sumOf { it.second.entry.credits }

    private inner class MemoryProducts : Products {
        override fun sold() = products.values.filter { !it.archived }.sortedBy { it.price }

        override fun find(id: ProductId) = products[id]

        override fun save(product: Product) {
            products[product.id] = product
        }
    }

    private inner class MemoryPurchases : Purchases {
        override fun find(id: PurchaseId) = purchases[id]

        override fun paidWith(payment: PaymentRef) = purchases.values.find { it.payment == payment }

        override fun save(purchase: Purchase) {
            purchases[purchase.id] = purchase
        }

        override fun newest(
            before: PurchaseId?,
            limit: Int,
        ) = purchases.values.filter { it.state in setOf(PurchaseState.PAID, PurchaseState.REFUNDED) }.take(limit)
    }

    private inner class MemoryMemberships : Memberships {
        override fun find(purchase: PurchaseId) = memberships[purchase]

        override fun of(person: ActorId) = memberships.values.filter { it.person == person }

        override fun save(membership: Membership) {
            memberships[membership.purchase] = membership
        }
    }

    private inner class MemoryLedger : Ledger {
        private var isLocked = false

        override fun lock(
            tenant: TenantId,
            person: ActorId,
        ) {
            check(inWork)
            isLocked = true
        }

        override fun lots(person: ActorId) =
            lots
                .filter {
                    it.value.first == person && left(
                        it.key,
                    ) > 0
                }.map { Lot(it.key, left(it.key), it.value.second) }

        override fun lotsOf(entries: List<Entry>) =
            entries.map { it.lot }.distinct().map { Lot(it, left(it), lots.getValue(it).second) }

        override fun post(
            person: ActorId,
            posting: Posting,
            at: Instant,
        ) {
            check(isLocked) { "Lock the person first" }
            posting.lots.forEach { check(lots.put(it.id, person to it.expiresAt) == null) { "The lot exists" } }
            posting.entries.forEach { lines += person to Line(it, at) }
            check(lots.keys.all { left(it) >= 0 }) { "Nobody has less than nothing" }
        }

        override fun entries(
            reason: String,
            kind: EntryKind,
        ) = lines.map { it.second.entry }.filter { it.reason == reason && it.kind == kind }

        override fun newest(
            person: ActorId,
            limit: Int,
        ) = lines.filter { it.first == person }.map { it.second }.reversed()
    }

    private inner class MemoryInvoices : Invoices {
        override fun find(ref: InvoiceRef) = invoices[ref]?.first

        override fun save(
            invoice: Invoice,
            credits: Int,
            purchase: PurchaseId?,
        ) {
            invoices[invoice.ref] = Triple(invoice, invoices[invoice.ref]?.second ?: credits, purchase)
        }

        override fun ofPurchase(purchase: PurchaseId) =
            invoices.values.filter { it.third == purchase }.map { it.first.ref }

        override fun of(
            person: ActorId?,
            limit: Int,
        ) = invoices.values.map { it.first }.filter { it.person == person }

        override fun booked(
            from: Instant,
            to: Instant,
        ) = invoices.values
            .filter { it.first.person != null && it.first.status == InvoiceStatus.PAID }
            .map { (invoice, credits) ->
                val granted = lines.map { it.second.entry }.filter { it.reason == reasonOf(invoice.ref) }
                Booked(invoice.ref, invoice.amount, credits, granted.sumOf { it.credits })
            }
    }
}
