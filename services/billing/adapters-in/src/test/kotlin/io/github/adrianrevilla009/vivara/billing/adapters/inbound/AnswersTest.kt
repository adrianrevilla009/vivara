package io.github.adrianrevilla009.vivara.billing.adapters.inbound

import io.github.adrianrevilla009.vivara.billing.application.Account
import io.github.adrianrevilla009.vivara.billing.application.CheckBooks
import io.github.adrianrevilla009.vivara.billing.application.Credits
import io.github.adrianrevilla009.vivara.billing.application.KeepCredits
import io.github.adrianrevilla009.vivara.billing.application.Line
import io.github.adrianrevilla009.vivara.billing.application.PlanView
import io.github.adrianrevilla009.vivara.billing.application.Report
import io.github.adrianrevilla009.vivara.billing.application.RunAccount
import io.github.adrianrevilla009.vivara.billing.application.SellProducts
import io.github.adrianrevilla009.vivara.billing.application.Shop
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.Difference
import io.github.adrianrevilla009.vivara.billing.domain.Entry
import io.github.adrianrevilla009.vivara.billing.domain.EntryKind
import io.github.adrianrevilla009.vivara.billing.domain.Finding
import io.github.adrianrevilla009.vivara.billing.domain.Invoice
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceStatus
import io.github.adrianrevilla009.vivara.billing.domain.Lot
import io.github.adrianrevilla009.vivara.billing.domain.LotId
import io.github.adrianrevilla009.vivara.billing.domain.Membership
import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.Offer
import io.github.adrianrevilla009.vivara.billing.domain.PaymentRef
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.Product
import io.github.adrianrevilla009.vivara.billing.domain.ProductId
import io.github.adrianrevilla009.vivara.billing.domain.ProductName
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.billing.domain.Subscription
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionRef
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.billing.domain.TenantPlan
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import java.net.URI
import java.time.Instant
import java.util.UUID

/** How what the use cases know becomes what clients read. */
class AnswersTest {
    private val sell = mockk<SellProducts>()
    private val keep = mockk<KeepCredits>()
    private val run = mockk<RunAccount>()
    private val check = mockk<CheckBooks>()
    private val shop = ShopController(sell)
    private val credits = CreditsController(keep)
    private val money = MoneyController(run, check)
    private val context = RequestContext(TenantId.new(), Actor.User(ActorId.new()))
    private val key = IdempotencyKey("key-0001")
    private val now = Instant.parse("2026-06-01T10:00:00Z")
    private val id = UUID.randomUUID()
    private val yoga = ProductName("Yoga")
    private val pack = Offer.Pack(10, 90)
    private val subscription = Subscription(SubscriptionRef("sub_1"), SubscriptionStatus.PAST_DUE, true, now)
    private val invoice =
        Invoice(InvoiceRef("in_1"), null, "V-1", Money(4_900), InvoiceStatus.PAID, "https://a", "https://b", now)
    private val seen = InvoiceBody("V-1", 4_900, "PAID", now, "https://a", "https://b")

    @Test
    fun `the shop shows packs and memberships`() {
        val unlimited = Product(ProductId(id), yoga, Money(9_900), Offer.Membership(null))
        every { sell.shop(context) } returns
            Shop(true, listOf(Product(ProductId(id), yoga, Money(500), pack), unlimited))
        shop.shop(context) shouldBe
            ShopBody(
                true,
                listOf(
                    ProductBody(id, "Yoga", 500, OfferBody("PACK", 10, 90)),
                    ProductBody(id, "Yoga", 9_900, OfferBody("MEMBERSHIP", null, null)),
                ),
            )
    }

    @Test
    fun `products are added and bought`() {
        val offer = Offer.Membership(8)
        every { sell.add(context, key, yoga, Money(500), pack) } returns Outcome.success(ProductId(id))
        every { sell.add(context, key, yoga, Money(500), offer) } returns Outcome.success(ProductId(id))
        every { sell.archive(context, ProductId(id)) } returns Outcome.success(Unit)
        every { sell.buy(context, key, ProductId(id)) } returns Outcome.success(URI("https://pay"))
        listOf(OfferBody("PACK", 10, 90), OfferBody("MEMBERSHIP", 8, null)).forEach {
            shop.add(context, "$key", ProductRequest("Yoga", 500, it)) shouldBe Created("$id")
        }
        shop.archive(context, id)
        shop.buy(context, "$key", PurchaseRequest(id)) shouldBe PageBody("https://pay")
    }

    @Test
    fun `credits come with their history`() {
        val lot = LotId(UUID.randomUUID())
        val line = Line(Entry(lot, EntryKind.SPEND, -2, "booking:1"), now)
        val known = Credits(3, false, listOf(Lot(lot, 3, now)), listOf(line))
        val body = CreditsBody(3, false, listOf(LotBody(3, now)), listOf(LineBody("SPEND", -2, now)))
        every { keep.mine(context) } returns known
        every { keep.of(context, ActorId(id)) } returns Outcome.success(known)
        every { keep.give(context, key, ActorId(id), 5, 30) } returns Outcome.success(Unit)
        credits.mine(context) shouldBe body
        credits.of(context, id) shouldBe body
        credits.give(context, id, "$key", GiveRequest(5, 30))
        verify(exactly = 1) { keep.give(context, key, ActorId(id), 5, 30) }
    }

    @Test
    fun `memberships and invoices are listed`() {
        val membership = Membership(PurchaseId(id), ActorId(id), yoga, 8, subscription, now)
        every { keep.memberships(context) } returns listOf(membership)
        every { keep.invoices(context) } returns listOf(invoice)
        every { keep.end(context, PurchaseId(id)) } returns Outcome.success(Unit)
        credits.memberships(context).items shouldContainExactly
            listOf(MembershipBody(id, "Yoga", 8, "PAST_DUE", true, now))
        credits.invoices(context).items shouldContainExactly listOf(seen)
        credits.end(context, id)
        verify(exactly = 1) { keep.end(context, PurchaseId(id)) }
    }

    @Test
    fun `the account is there, incomplete or missing`() {
        val ref = AccountRef("acct_1")
        every { run.account(context) } returnsMany
            listOf(null, Account(ref, false), Account(ref, true)).map { Outcome.success(it) }
        List(3) { money.account(context).state } shouldContainExactly listOf("NONE", "INCOMPLETE", "READY")
        every { run.onboard(context) } returns Outcome.success(URI("https://onboard"))
        money.onboard(context) shouldBe PageBody("https://onboard")
    }

    @Test
    fun `the plan is the one in force`() {
        val plan = TenantPlan(Plan.GROWTH, subscription)
        every { run.plan(context) } returnsMany
            listOf(PlanView(null, emptyList()), PlanView(plan, listOf(invoice))).map { Outcome.success(it) }
        val prices = listOf(PlanPrice("STARTER", 0), PlanPrice("GROWTH", 4_900), PlanPrice("UNLIMITED", 14_900))
        money.plan(context) shouldBe PlanBody("STARTER", null, false, null, prices, emptyList())
        money.plan(context) shouldBe PlanBody("GROWTH", "PAST_DUE", true, now, prices, listOf(seen))
        every { run.choose(context, key, Plan.GROWTH) } returnsMany
            listOf(URI("https://pay"), null).map { Outcome.success(it) }
        List(2) { money.choose(context, "$key", PlanRequest("GROWTH")).url } shouldContainExactly
            listOf("https://pay", null)
        every { run.end(context) } returns Outcome.success(Unit)
        money.endPlan(context)
        verify(exactly = 1) { run.end(context) }
    }

    @Test
    fun `purchases come page by page`() {
        val sold =
            Purchase(PurchaseId(id), ActorId(id), yoga, Money(500), pack, now).paid(PaymentRef("pi_1"))
        every { check.purchases(context, null, any()) } returns Outcome.success(listOf(sold))
        every { check.purchases(context, PurchaseId(id), 1) } returns Outcome.success(emptyList())
        val item = PurchaseBody(id, id, "Yoga", 500, OfferBody("PACK", 10, 90), now, "PAID", true)
        money.purchases(context, null, 1) shouldBe PurchasePage(listOf(item), id)
        money.purchases(context, null, 2).next shouldBe null
        money.purchases(context, id, 1) shouldBe PurchasePage(emptyList(), null)
        every { check.refund(context, PurchaseId(id)) } returns Outcome.success(Unit)
        money.refund(context, id)
        verify(exactly = 1) { check.refund(context, PurchaseId(id)) }
    }

    @Test
    fun `a report names what differs`() {
        val finding = Finding(InvoiceRef("in_1"), Difference.CREDITS)
        every { check.reconcile(context, now, now.plusSeconds(60)) } returns
            Outcome.success(Report(2, 900, 1, listOf(finding)))
        money.reconcile(context, PeriodRequest("2026-06-01T12:00:00+02:00", "2026-06-01T10:01:00Z")) shouldBe
            ReportBody(2, 900, 1, listOf(FindingBody("in_1", "CREDITS")))
    }

    @Test
    fun `the clock writes off what ran out`() {
        every { keep.expire() } returns Unit
        ExpirySchedule(keep).expire()
        verify(exactly = 1) { keep.expire() }
    }
}
