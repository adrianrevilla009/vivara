package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import io.github.adrianrevilla009.vivara.billing.application.BookingPayments
import io.github.adrianrevilla009.vivara.billing.application.Invoices
import io.github.adrianrevilla009.vivara.billing.application.Ledger
import io.github.adrianrevilla009.vivara.billing.application.Line
import io.github.adrianrevilla009.vivara.billing.domain.Booked
import io.github.adrianrevilla009.vivara.billing.domain.BookingId
import io.github.adrianrevilla009.vivara.billing.domain.BookingPayment
import io.github.adrianrevilla009.vivara.billing.domain.BookingPaymentState
import io.github.adrianrevilla009.vivara.billing.domain.Entry
import io.github.adrianrevilla009.vivara.billing.domain.EntryKind
import io.github.adrianrevilla009.vivara.billing.domain.Invoice
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceStatus
import io.github.adrianrevilla009.vivara.billing.domain.Lot
import io.github.adrianrevilla009.vivara.billing.domain.LotId
import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.Posting
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.sql.ResultSet
import java.time.Instant

@Component
class JdbcLedger(
    private val jdbc: JdbcClient,
) : Ledger {
    override fun lock(
        tenant: TenantId,
        person: ActorId,
    ) {
        jdbc
            .sql("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:name, 0))")
            .param("name", "credits:$tenant:$person")
            .query(Int::class.java)
            .single()
    }

    override fun lots(person: ActorId): List<Lot> =
        jdbc
            .sql(
                "$LOTS WHERE l.person_id = :person GROUP BY l.id HAVING sum(e.credits) > 0 ORDER BY l.expires_at, l.id",
            ).param("person", person.value)
            .query { row, _ -> row.lot() }
            .list()

    override fun lotsOf(entries: List<Entry>): List<Lot> =
        if (entries.isEmpty()) {
            emptyList()
        } else {
            jdbc
                .sql("$LOTS WHERE l.id IN (:lots) GROUP BY l.id")
                .param("lots", entries.map { it.lot.value })
                .query { row, _ -> row.lot() }
                .list()
        }

    private fun ResultSet.lot() = Lot(LotId(uuid("id")), getInt("left_over"), instantOrNull("expires_at"))

    override fun post(
        person: ActorId,
        posting: Posting,
        at: Instant,
    ) {
        posting.lots.forEach { lot ->
            jdbc
                .sql(
                    "INSERT INTO credit_lot (id, tenant_id, person_id, expires_at) " +
                        "VALUES (:id, $TENANT, :person, :expiry)",
                ).param("id", lot.id.value)
                .param("person", person.value)
                .param("expiry", lot.expiresAt?.sql())
                .update()
        }
        posting.entries.forEach { entry ->
            jdbc
                .sql(
                    """
                    INSERT INTO credit_entry (tenant_id, person_id, lot_id, kind, credits, reason, at)
                    VALUES ($TENANT, :person, :lot, :kind, :credits, :reason, :at)
                    """,
                ).param("person", person.value)
                .param("lot", entry.lot.value)
                .param("kind", entry.kind.name)
                .param("credits", entry.credits)
                .param("reason", entry.reason)
                .param("at", at.sql())
                .update()
        }
    }

    override fun entries(
        reason: String,
        kind: EntryKind,
    ): List<Entry> =
        jdbc
            .sql("SELECT * FROM credit_entry WHERE reason = :reason AND kind = :kind ORDER BY id")
            .param("reason", reason)
            .param("kind", kind.name)
            .query { row, _ -> row.entry() }
            .list()

    override fun newest(
        person: ActorId,
        limit: Int,
    ): List<Line> =
        jdbc
            .sql("SELECT * FROM credit_entry WHERE person_id = :person ORDER BY id DESC LIMIT :limit")
            .param("person", person.value)
            .param("limit", limit)
            .query { row, _ -> Line(row.entry(), row.instant("at")) }
            .list()

    private fun ResultSet.entry() =
        Entry(LotId(uuid("lot_id")), EntryKind.valueOf(getString("kind")), getInt("credits"), getString("reason"))

    private companion object {
        const val LOTS =
            """
            SELECT l.id, l.expires_at, coalesce(sum(e.credits), 0) AS left_over
            FROM credit_lot l LEFT JOIN credit_entry e ON e.lot_id = l.id
            """
    }
}

@Component
class JdbcBookingPayments(
    private val jdbc: JdbcClient,
) : BookingPayments {
    override fun find(booking: BookingId): BookingPayment? =
        jdbc
            .sql("SELECT * FROM booking_payment WHERE booking_id = :booking")
            .param("booking", booking.value)
            .query { row, _ ->
                BookingPayment(
                    booking,
                    ActorId(row.uuid("person_id")),
                    BookingPaymentState.valueOf(row.getString("state")),
                )
            }.optional()
            .orElse(null)

    override fun save(payment: BookingPayment) {
        jdbc
            .sql(
                """
                INSERT INTO booking_payment (booking_id, tenant_id, person_id, state) VALUES (:booking, $TENANT, :person, :state)
                ON CONFLICT (booking_id) DO UPDATE SET state = excluded.state
                """,
            ).param("booking", payment.booking.value)
            .param("person", payment.person.value)
            .param("state", payment.state.name)
            .update()
    }
}

@Component
class JdbcInvoices(
    private val jdbc: JdbcClient,
) : Invoices {
    override fun find(ref: InvoiceRef): Invoice? =
        jdbc
            .sql("SELECT * FROM invoice WHERE ref = :ref")
            .param("ref", ref.value)
            .query { row, _ -> row.invoice() }
            .optional()
            .orElse(null)

    override fun save(
        invoice: Invoice,
        credits: Int,
        purchase: PurchaseId?,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO invoice (ref, tenant_id, person_id, purchase_id, number, cents, credits, status, page, pdf, issued_at)
                VALUES (:ref, $TENANT, :person, :purchase, :number, :cents, :credits, :status, :page, :pdf, :issuedAt)
                ON CONFLICT (ref) DO UPDATE
                SET number = excluded.number, cents = excluded.cents, status = excluded.status,
                    page = excluded.page, pdf = excluded.pdf
                """,
            ).param("ref", invoice.ref.value)
            .param("person", invoice.person?.value)
            .param("purchase", purchase?.value)
            .param("number", invoice.number)
            .param("cents", invoice.amount.cents)
            .param("credits", credits)
            .param("status", invoice.status.name)
            .param("page", invoice.page)
            .param("pdf", invoice.pdf)
            .param("issuedAt", invoice.issuedAt.sql())
            .update()
    }

    override fun ofPurchase(purchase: PurchaseId): List<InvoiceRef> =
        jdbc
            .sql("SELECT ref FROM invoice WHERE purchase_id = :purchase")
            .param("purchase", purchase.value)
            .query { row, _ -> InvoiceRef(row.getString("ref")) }
            .list()

    override fun of(
        person: ActorId?,
        limit: Int,
    ): List<Invoice> =
        jdbc
            .sql(
                """
                SELECT * FROM invoice WHERE person_id IS NOT DISTINCT FROM cast(:person AS uuid)
                ORDER BY issued_at DESC, ref LIMIT :limit
                """,
            ).param("person", person?.value)
            .param("limit", limit)
            .query { row, _ -> row.invoice() }
            .list()

    override fun booked(
        from: Instant,
        to: Instant,
    ): List<Booked> =
        jdbc
            .sql(
                """
                SELECT i.ref, i.cents, i.credits, coalesce(sum(e.credits), 0) AS granted
                FROM invoice i LEFT JOIN credit_entry e ON e.reason = 'invoice:' || i.ref AND e.kind = 'GRANT'
                WHERE i.person_id IS NOT NULL AND i.status = 'PAID' AND i.issued_at >= :from AND i.issued_at < :to
                GROUP BY i.ref ORDER BY i.ref
                """,
            ).param("from", from.sql())
            .param("to", to.sql())
            .query { row, _ ->
                Booked(
                    InvoiceRef(row.getString("ref")),
                    Money(row.getLong("cents")),
                    row.getInt("credits"),
                    row.getInt("granted"),
                )
            }.list()

    private fun ResultSet.invoice() =
        Invoice(
            InvoiceRef(getString("ref")),
            uuidOrNull("person_id")?.let(::ActorId),
            getString("number"),
            Money(getLong("cents")),
            InvoiceStatus.valueOf(getString("status")),
            getString("page"),
            getString("pdf"),
            instant("issued_at"),
        )
}
