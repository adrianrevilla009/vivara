package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.Booked
import io.github.adrianrevilla009.vivara.billing.domain.BookingId
import io.github.adrianrevilla009.vivara.billing.domain.BookingPayment
import io.github.adrianrevilla009.vivara.billing.domain.Entry
import io.github.adrianrevilla009.vivara.billing.domain.EntryKind
import io.github.adrianrevilla009.vivara.billing.domain.Invoice
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.Lot
import io.github.adrianrevilla009.vivara.billing.domain.LotId
import io.github.adrianrevilla009.vivara.billing.domain.Membership
import io.github.adrianrevilla009.vivara.billing.domain.PaymentRef
import io.github.adrianrevilla009.vivara.billing.domain.Posting
import io.github.adrianrevilla009.vivara.billing.domain.Product
import io.github.adrianrevilla009.vivara.billing.domain.ProductId
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.billing.domain.TenantPlan
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.time.Instant
import java.util.UUID

/** Runs work in one transaction that sees one tenant. Never call the payment provider inside [run]. */
interface Work {
    fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T

    /**
     * Like [run], but what concerns the provider in this tenant happens one after another. Only
     * here the provider may be called inside: what it says is then newer than all that is stored.
     * Fails with a temporary [ProviderFailure] when others take too long.
     */
    fun <T : Any> withProvider(
        tenant: TenantId,
        work: () -> T,
    ): T

    /** People with credits whose time ran out before [now]; for the scheduler. */
    fun withExpiredCredits(now: Instant): List<Pair<TenantId, ActorId>>
}

/** Runs a command once per key, unless it refuses; call it inside [Work]. */
fun interface CommandLog {
    fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String>
}

interface Products {
    /** Those that are sold, in the order of their price. */
    fun sold(): List<Product>

    fun find(id: ProductId): Product?

    fun save(product: Product)
}

/** The account of a tenant with the payment provider. */
data class Account(
    val ref: AccountRef,
    /** Whether the provider knows enough about the tenant to take money for it. */
    val takesMoney: Boolean,
)

interface Accounts {
    fun current(): Account?

    fun save(account: Account)

    /** Whose account it is. The provider's messages name nobody else. */
    fun ownerOf(ref: AccountRef): TenantId?
}

interface Purchases {
    fun find(id: PurchaseId): Purchase?

    fun paidWith(payment: PaymentRef): Purchase?

    fun save(purchase: Purchase)

    /** Paid ones and those paid back, newest first. */
    fun newest(
        before: PurchaseId?,
        limit: Int,
    ): List<Purchase>
}

interface Memberships {
    fun find(purchase: PurchaseId): Membership?

    fun of(person: ActorId): List<Membership>

    fun save(membership: Membership)
}

/** A line of the ledger with its time, for people to read. */
data class Line(
    val entry: Entry,
    val at: Instant,
)

/** The ledger. Nothing in it is changed or deleted. */
interface Ledger {
    /** Makes other changes of the person's credits wait until the transaction ends. */
    fun lock(
        tenant: TenantId,
        person: ActorId,
    )

    /** Every lot of the person that has something left. */
    fun lots(person: ActorId): List<Lot>

    /** The lots of these entries, empty ones too. */
    fun lotsOf(entries: List<Entry>): List<Lot>

    fun post(
        person: ActorId,
        posting: Posting,
        at: Instant,
    )

    fun entries(
        reason: String,
        kind: EntryKind,
    ): List<Entry>

    fun newest(
        person: ActorId,
        limit: Int,
    ): List<Line>
}

interface BookingPayments {
    fun find(booking: BookingId): BookingPayment?

    fun save(payment: BookingPayment)
}

interface Invoices {
    fun find(ref: InvoiceRef): Invoice?

    /** [credits] is what the ledger should have for it once it is paid. */
    fun save(
        invoice: Invoice,
        credits: Int,
        purchase: PurchaseId?,
    )

    fun ofPurchase(purchase: PurchaseId): List<InvoiceRef>

    /** Newest first; [person] null for what the tenant pays. */
    fun of(
        person: ActorId?,
        limit: Int,
    ): List<Invoice>

    /** Paid invoices of the tenant's customers from [from] to [to], with what the ledger says about them. */
    fun booked(
        from: Instant,
        to: Instant,
    ): List<Booked>
}

interface TenantPlans {
    fun current(): TenantPlan?

    fun save(plan: TenantPlan)
}

/** Notes which messages of the provider were taken in. */
fun interface News {
    /** False when the message was taken in before. */
    fun isNew(id: String): Boolean
}

interface BillingEvents {
    /** The answer to a booking that asked for credits. */
    fun answered(
        tenant: TenantId,
        payment: BookingPayment,
        at: Instant,
    )

    fun planChanged(
        tenant: TenantId,
        plan: TenantPlan,
        at: Instant,
    )
}

/** Writes who did what with money; call it inside [Work]. */
fun interface Trail {
    fun record(
        tenant: TenantId,
        actor: Actor,
        action: String,
        target: Pair<String, String>,
        details: Map<String, String>,
    )
}

/** The books of a tenant, which most use cases need together. */
class Books(
    val purchases: Purchases,
    val memberships: Memberships,
    val ledger: Ledger,
    val invoices: Invoices,
)

/** Names of lots that belong to an invoice, so that granting twice is impossible. */
internal fun lotOf(invoice: InvoiceRef) = LotId(UUID.nameUUIDFromBytes(reasonOf(invoice).toByteArray()))
