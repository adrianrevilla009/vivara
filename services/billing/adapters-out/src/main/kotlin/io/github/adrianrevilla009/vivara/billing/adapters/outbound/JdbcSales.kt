package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import io.github.adrianrevilla009.vivara.billing.application.Account
import io.github.adrianrevilla009.vivara.billing.application.Accounts
import io.github.adrianrevilla009.vivara.billing.application.Memberships
import io.github.adrianrevilla009.vivara.billing.application.Products
import io.github.adrianrevilla009.vivara.billing.application.Purchases
import io.github.adrianrevilla009.vivara.billing.application.TenantPlans
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.CheckoutRef
import io.github.adrianrevilla009.vivara.billing.domain.Membership
import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.PaymentRef
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.Product
import io.github.adrianrevilla009.vivara.billing.domain.ProductId
import io.github.adrianrevilla009.vivara.billing.domain.ProductName
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseState
import io.github.adrianrevilla009.vivara.billing.domain.TenantPlan
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.sql.ResultSet

@Component
class JdbcProducts(
    private val jdbc: JdbcClient,
) : Products {
    override fun sold(): List<Product> =
        jdbc.sql("SELECT * FROM product WHERE NOT archived ORDER BY cents, id").query { row, _ -> row.product() }.list()

    override fun find(id: ProductId): Product? =
        jdbc
            .sql("SELECT * FROM product WHERE id = :id")
            .param("id", id.value)
            .query { row, _ -> row.product() }
            .optional()
            .orElse(null)

    override fun save(product: Product) {
        jdbc
            .sql(
                """
                INSERT INTO product (id, tenant_id, name, cents, kind, credits, valid_days, archived)
                VALUES (:id, $TENANT, :name, :cents, :kind, :credits, :days, :archived)
                ON CONFLICT (id) DO UPDATE SET archived = excluded.archived
                """,
            ).params(product.offer.columns())
            .param("id", product.id.value)
            .param("name", product.name.value)
            .param("cents", product.price.cents)
            .param("archived", product.archived)
            .update()
    }

    private fun ResultSet.product() =
        Product(
            ProductId(uuid("id")),
            ProductName(getString("name")),
            Money(getLong("cents")),
            offer(),
            getBoolean("archived"),
        )
}

@Component
class JdbcAccounts(
    private val jdbc: JdbcClient,
    private val transaction: TenantTransaction,
) : Accounts {
    override fun current(): Account? =
        jdbc
            .sql("SELECT * FROM account")
            .query { row, _ -> Account(AccountRef(row.getString("ref")), row.getBoolean("takes_money")) }
            .optional()
            .orElse(null)

    /** The first account stays: two people who begin at once must not leave money in a forgotten one. */
    override fun save(account: Account) {
        jdbc
            .sql(
                """
                INSERT INTO account (tenant_id, ref, takes_money) VALUES ($TENANT, :ref, :takesMoney)
                ON CONFLICT (tenant_id) DO UPDATE SET takes_money = excluded.takes_money WHERE account.ref = excluded.ref
                """,
            ).param("ref", account.ref.value)
            .param("takesMoney", account.takesMoney)
            .update()
    }

    override fun ownerOf(ref: AccountRef): TenantId? =
        transaction
            .executeAcrossTenants(Actor.System) {
                jdbc
                    .sql("SELECT tenant_id FROM account WHERE ref = :ref")
                    .param("ref", ref.value)
                    .query { row, _ -> TenantId(row.uuid("tenant_id")) }
                    .list()
            }.firstOrNull()
}

@Component
class JdbcPurchases(
    private val jdbc: JdbcClient,
) : Purchases {
    override fun find(id: PurchaseId): Purchase? = one("id = :value", id.value)

    override fun paidWith(payment: PaymentRef): Purchase? = one("payment = :value", payment.value)

    /** Locks it: news about its payment and about paying it back may come at the same time. */
    private fun one(
        where: String,
        value: Any,
    ): Purchase? =
        jdbc
            .sql("SELECT * FROM purchase WHERE $where FOR UPDATE")
            .param("value", value)
            .query { row, _ -> row.purchase() }
            .optional()
            .orElse(null)

    override fun save(purchase: Purchase) {
        jdbc
            .sql(
                """
                INSERT INTO purchase (id, tenant_id, person_id, name, cents, kind, credits, valid_days, at, state, payment, checkout)
                VALUES (:id, $TENANT, :person, :name, :cents, :kind, :credits, :days, :at, :state, :payment, :checkout)
                ON CONFLICT (id) DO UPDATE SET state = excluded.state, payment = excluded.payment,
                  checkout = excluded.checkout
                """,
            ).params(purchase.offer.columns())
            .param("id", purchase.id.value)
            .param("person", purchase.person.value)
            .param("name", purchase.name.value)
            .param("cents", purchase.price.cents)
            .param("at", purchase.at.sql())
            .param("state", purchase.state.name)
            .param("payment", purchase.payment?.value)
            .param("checkout", purchase.checkout?.value)
            .update()
    }

    override fun newest(
        before: PurchaseId?,
        limit: Int,
    ): List<Purchase> =
        jdbc
            .sql(
                """
                SELECT * FROM purchase
                WHERE state IN ('PAID', 'REFUNDED') AND (cast(:before AS uuid) IS NULL OR id < :before)
                ORDER BY id DESC LIMIT :limit
                """,
            ).param("before", before?.value)
            .param("limit", limit)
            .query { row, _ -> row.purchase() }
            .list()

    private fun ResultSet.purchase() =
        Purchase(
            PurchaseId(uuid("id")),
            ActorId(uuid("person_id")),
            ProductName(getString("name")),
            Money(getLong("cents")),
            offer(),
            instant("at"),
            PurchaseState.valueOf(getString("state")),
            getString("payment")?.let(::PaymentRef),
            getString("checkout")?.let(::CheckoutRef),
        )
}

@Component
class JdbcMemberships(
    private val jdbc: JdbcClient,
) : Memberships {
    override fun find(purchase: PurchaseId): Membership? = select("purchase_id = :value", purchase.value).firstOrNull()

    override fun of(person: ActorId): List<Membership> =
        select("person_id = :value ORDER BY purchase_id DESC", person.value)

    private fun select(
        where: String,
        value: Any,
    ): List<Membership> =
        jdbc
            .sql("SELECT * FROM membership WHERE $where")
            .param("value", value)
            .query { row, _ ->
                Membership(
                    PurchaseId(row.uuid("purchase_id")),
                    ActorId(row.uuid("person_id")),
                    ProductName(row.getString("name")),
                    row.intOrNull("monthly_credits"),
                    row.subscription(),
                    row.instantOrNull("paid_until"),
                )
            }.list()

    override fun save(membership: Membership) {
        jdbc
            .sql(
                """
                INSERT INTO membership (purchase_id, tenant_id, person_id, name, monthly_credits,
                                        subscription, status, ending, period_end, paid_until)
                VALUES (:purchase, $TENANT, :person, :name, :credits, :ref, :status, :ending, :end, :paidUntil)
                ON CONFLICT (purchase_id) DO UPDATE
                SET subscription = excluded.subscription, status = excluded.status, ending = excluded.ending,
                    period_end = excluded.period_end, paid_until = excluded.paid_until
                """,
            ).params(membership.subscription.columns())
            .param("purchase", membership.purchase.value)
            .param("person", membership.person.value)
            .param("name", membership.name.value)
            .param("credits", membership.monthlyCredits)
            .param("paidUntil", membership.paidUntil?.sql())
            .update()
    }
}

@Component
class JdbcTenantPlans(
    private val jdbc: JdbcClient,
) : TenantPlans {
    override fun current(): TenantPlan? =
        jdbc
            .sql("SELECT * FROM tenant_plan")
            .query { row, _ -> TenantPlan(Plan.valueOf(row.getString("plan")), row.subscription()) }
            .optional()
            .orElse(null)

    override fun save(plan: TenantPlan) {
        jdbc
            .sql(
                """
                INSERT INTO tenant_plan (tenant_id, plan, subscription, status, ending, period_end)
                VALUES ($TENANT, :plan, :ref, :status, :ending, :end)
                ON CONFLICT (tenant_id) DO UPDATE
                SET plan = excluded.plan, subscription = excluded.subscription, status = excluded.status,
                    ending = excluded.ending, period_end = excluded.period_end
                """,
            ).params(plan.subscription.columns())
            .param("plan", plan.plan.name)
            .update()
    }
}
