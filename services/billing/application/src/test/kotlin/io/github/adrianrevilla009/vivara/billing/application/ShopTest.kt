package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.BookingId
import io.github.adrianrevilla009.vivara.billing.domain.BookingPaymentState
import io.github.adrianrevilla009.vivara.billing.domain.Difference
import io.github.adrianrevilla009.vivara.billing.domain.Finding
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceStatus
import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.Offer
import io.github.adrianrevilla009.vivara.billing.domain.ProductId
import io.github.adrianrevilla009.vivara.billing.domain.ProductName
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseState
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

class ShopTest {
    private val desk = Desk().apply { account = Account(AccountRef("acct_1"), takesMoney = true) }
    private val ana = desk.person()
    private val account = AccountRef("acct_1")
    private var messages = 0

    private fun sell(
        offer: Offer,
        cents: Long = 5_000,
    ): ProductId =
        desk.sell
            .add(desk.owner, desk.key(), ProductName("Ten classes"), Money(cents), offer)
            .getOrNull()
            .shouldNotBeNull()

    private fun buy(
        product: ProductId,
        who: RequestContext = ana,
    ): Purchase {
        desk.sell
            .buy(who, desk.key(), product)
            .getOrNull()
            .shouldNotBeNull()
        return desk.purchases.values.last()
    }

    private fun tell(
        subject: Subject,
        about: String,
        id: String = "evt_${messages++}",
    ) = desk.news.take(Message(id, subject, about, account))

    private fun balance(who: RequestContext = ana) = desk.credits.mine(who).balance

    private fun pack(): Purchase = buy(sell(Offer.Pack(10, 90)))

    @Test
    fun `only those who run the money change what is sold`() {
        val refused = Outcome.failure(Refusal.NOT_ALLOWED)
        desk.sell.add(ana, desk.key(), ProductName("X"), Money(500), Offer.Pack(1, 1)) shouldBe refused
        desk.sell.archive(ana, ProductId(UUID.randomUUID())) shouldBe refused
        desk.office.purchases(ana, null, 10) shouldBe refused
        desk.office.refund(ana, pack().id) shouldBe refused
        desk.office.reconcile(ana, Instant.EPOCH, Instant.MAX) shouldBe refused
        desk.credits.give(ana, desk.key(), ana.person, 5, 5) shouldBe refused
        desk.credits.of(ana, desk.owner.person) shouldBe refused
    }

    @Test
    fun `what is archived is not sold and what a tenant sells has an end`() {
        val product = sell(Offer.Pack(10, 90))
        desk.sell
            .shop(ana)
            .products
            .map { it.id } shouldContainExactly listOf(product)
        desk.sell.archive(desk.owner, product) shouldBe Outcome.success(Unit)
        desk.sell
            .shop(ana)
            .products
            .shouldBeEmpty()
        desk.sell.buy(ana, desk.key(), product) shouldBe Outcome.failure(Refusal.ARCHIVED)
        desk.sell.buy(ana, desk.key(), ProductId(UUID.randomUUID())) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        desk.sell.archive(desk.owner, ProductId(UUID.randomUUID())) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        repeat(50) { sell(Offer.Pack(1, 1)) }
        desk.sell.add(desk.owner, desk.key(), ProductName("X"), Money(500), Offer.Pack(1, 1)) shouldBe
            Outcome.failure(Refusal.LIMIT_REACHED)
    }

    @Test
    fun `nothing is sold without an account that takes money`() {
        val product = sell(Offer.Pack(10, 90))
        desk.account = Account(account, takesMoney = false)
        desk.sell.shop(ana).isOpen shouldBe false
        desk.sell.buy(ana, desk.key(), product) shouldBe Outcome.failure(Refusal.CANNOT_SELL)
        tell(Subject.ACCOUNT, "acct_1")
        desk.sell.shop(ana).isOpen shouldBe true
    }

    @Test
    fun `the same key buys once, also when the provider was away`() {
        val product = sell(Offer.Pack(10, 90))
        val key = desk.key()
        desk.provider.isAway = true
        desk.sell.buy(ana, key, product) shouldBe Outcome.failure(Refusal.PROVIDER_AWAY)
        desk.provider.isAway = false
        val page = desk.sell.buy(ana, key, product)
        desk.sell.buy(ana, key, product) shouldBe page
        desk.purchases.size shouldBe 1
    }

    @Test
    fun `a paid invoice brings the credits once, however often and in whatever order the news comes`() {
        val purchase = pack()
        balance() shouldBe 0
        val invoice = desk.provider.paid(purchase)
        tell(Subject.INVOICE, invoice.value, "evt_a")
        tell(Subject.INVOICE, invoice.value, "evt_a")
        tell(Subject.INVOICE, invoice.value, "evt_b")
        tell(Subject.CHECKOUT, "cs_${purchase.id}")
        balance() shouldBe 10
        desk.purchases.getValue(purchase.id).state shouldBe PurchaseState.PAID
        desk.credits.invoices(ana).map { it.amount } shouldContainExactly listOf(purchase.price)
        desk.office.purchases(desk.owner, null, 10).map { it.size } shouldBe Outcome.success(1)
    }

    @Test
    fun `an invoice that is not paid brings nothing and an old page only ends`() {
        val purchase = pack()
        desk.provider.invoice("in_1", purchase.price, purchase.id, null, InvoiceStatus.OPEN)
        tell(Subject.INVOICE, "in_1")
        balance() shouldBe 0
        desk.credits
            .invoices(ana)
            .single()
            .amount shouldBe purchase.price
        desk.provider.checkouts["cs_1"] = CheckoutFacts(purchase.id, isPaid = false, isExpired = true, null)
        tell(Subject.CHECKOUT, "cs_1")
        desk.purchases.getValue(purchase.id).state shouldBe PurchaseState.EXPIRED
    }

    @Test
    fun `news about an unknown account or purchase changes nothing`() {
        val invoice = desk.provider.invoice("in_1", Money(100), null, null)
        desk.news.take(Message("evt", Subject.INVOICE, invoice.value, AccountRef("acct_9")))
        tell(Subject.INVOICE, invoice.value)
        desk.provider.checkouts["cs_1"] = CheckoutFacts(null, isPaid = true, isExpired = false, null)
        tell(Subject.CHECKOUT, "cs_1")
        desk.invoices.size shouldBe 0
    }

    @Test
    fun `news is not noted when the provider cannot be asked, so it can come again`() {
        val invoice = desk.provider.paid(pack())
        desk.provider.isAway = true
        shouldThrow<ProviderFailure> { tell(Subject.INVOICE, invoice.value, "evt_a") }
        desk.provider.isAway = false
        tell(Subject.INVOICE, invoice.value, "evt_a")
        balance() shouldBe 10
    }

    @Test
    fun `paying back takes away what is left, once`() {
        val purchase = pack()
        desk.office.refund(desk.owner, purchase.id) shouldBe Outcome.failure(Refusal.NOT_REFUNDABLE)
        val invoice = desk.provider.paid(purchase)
        tell(Subject.INVOICE, invoice.value)
        tell(Subject.CHECKOUT, "cs_${purchase.id}")
        desk.bookings.pay(desk.tenant, BookingId(UUID.randomUUID()), ana.person, 3)
        desk.office.refund(desk.owner, purchase.id) shouldBe Outcome.success(Unit)
        balance() shouldBe 0
        tell(Subject.CHARGE, "pi_${purchase.id}")
        tell(Subject.CHARGE, "partly")
        tell(Subject.INVOICE, invoice.value)
        balance() shouldBe 0
        desk.purchases.getValue(purchase.id).state shouldBe PurchaseState.REFUNDED
        desk.provider.refunded shouldContainExactly listOf(purchase.id)
        desk.office.refund(desk.owner, purchase.id) shouldBe Outcome.failure(Refusal.NOT_REFUNDABLE)
        desk.trail shouldContain "purchase.refunded"
    }

    @Test
    fun `an invoice that is heard of after its refund brings no credits`() {
        val purchase = pack()
        val invoice = desk.provider.paid(purchase)
        tell(Subject.CHECKOUT, "cs_${purchase.id}")
        tell(Subject.CHARGE, "pi_${purchase.id}")
        tell(Subject.INVOICE, invoice.value)
        balance() shouldBe 0
        report().findings.shouldBeEmpty()
    }

    @Test
    fun `a refund counts even when it is the first news of the purchase`() {
        val purchase = pack()
        val invoice = desk.provider.paid(purchase)
        tell(Subject.CHARGE, "pi_${purchase.id}")
        tell(Subject.INVOICE, invoice.value)
        tell(Subject.CHECKOUT, "cs_${purchase.id}")
        balance() shouldBe 0
        desk.purchases.getValue(purchase.id).state shouldBe PurchaseState.REFUNDED
    }

    @Test
    fun `credits that come back after a refund stay when the refund is reported again`() {
        val purchase = pack()
        tell(Subject.INVOICE, desk.provider.paid(purchase).value)
        val booking = BookingId(UUID.randomUUID())
        desk.bookings.pay(desk.tenant, booking, ana.person, 3)
        tell(Subject.CHARGE, "pi_${purchase.id}")
        desk.bookings.release(desk.tenant, booking, ana.person)
        tell(Subject.CHARGE, "pi_${purchase.id}")
        balance() shouldBe 3
    }

    @Test
    fun `a refund that the provider does not take changes nothing`() {
        val purchase = pack()
        tell(Subject.INVOICE, desk.provider.paid(purchase).value)
        tell(Subject.CHECKOUT, "cs_${purchase.id}")
        desk.provider.isAway = true
        desk.office.refund(desk.owner, purchase.id) shouldBe Outcome.failure(Refusal.PROVIDER_AWAY)
        balance() shouldBe 10
    }

    @Test
    fun `every paid month brings its credits until the period ends`() {
        val purchase = buy(sell(Offer.Membership(8)))
        tell(Subject.INVOICE, desk.provider.month(purchase, "in_1").value)
        balance() shouldBe 8
        desk.time.advance(Duration.ofDays(30))
        balance() shouldBe 0
        desk.credits.expire()
        tell(Subject.INVOICE, desk.provider.month(purchase, "in_2").value)
        balance() shouldBe 8
        desk.lines.map { it.second.entry.credits } shouldContainExactly listOf(8, -8, 8)
        desk.sell.buy(ana, desk.key(), purchase.product()) shouldBe Outcome.failure(Refusal.ALREADY_MEMBER)
    }

    private fun Purchase.product() =
        desk.products.values
            .first { it.name == name }
            .id

    @Test
    fun `an unlimited membership pays for every class while its invoices are paid`() {
        val purchase = buy(sell(Offer.Membership(null)))
        val booking = BookingId(UUID.randomUUID())
        tell(Subject.INVOICE, desk.provider.month(purchase, "in_1", InvoiceStatus.OPEN).value)
        desk.credits.mine(ana).unlimited shouldBe false
        tell(Subject.INVOICE, desk.provider.month(purchase, "in_1").value)
        desk.credits.mine(ana).unlimited shouldBe true
        desk.bookings.pay(desk.tenant, booking, ana.person, 3)
        desk.bookings.release(desk.tenant, booking, ana.person)
        desk.answers.map { it.state } shouldContainExactly listOf(BookingPaymentState.PAID)
        desk.lines.shouldBeEmpty()
        desk.time.advance(Duration.ofDays(31))
        desk.credits.mine(ana).unlimited shouldBe false
    }

    @Test
    fun `whoever deletes their account pays for nothing any more, from this moment on`() {
        val purchase = buy(sell(Offer.Membership(8)))
        val other = buy(sell(Offer.Membership(8)), desk.owner)
        tell(Subject.INVOICE, desk.provider.month(purchase, "in_1").value)
        tell(Subject.INVOICE, desk.provider.month(other, "in_2").value)

        repeat(2) { desk.end.of(desk.tenant, ana.person) }

        fun subscription(of: Purchase) = desk.memberships.getValue(of.id).subscription
        desk.provider.stopped shouldContainExactly listOf(subscription(purchase).ref)
        subscription(purchase).status shouldBe SubscriptionStatus.ENDED
        subscription(other).status shouldBe SubscriptionStatus.ACTIVE
    }

    @Test
    fun `a membership ends with its period, for its owner and for those who leave`() {
        val product = sell(Offer.Membership(8))
        val purchase = buy(product)
        tell(Subject.INVOICE, desk.provider.month(purchase, "in_1").value)
        desk.credits.end(desk.owner, purchase.id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        desk.credits.end(ana, purchase.id) shouldBe Outcome.success(Unit)
        desk.credits
            .memberships(ana)
            .single()
            .subscription.ending shouldBe true
        desk.credits.end(ana, purchase.id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        balance() shouldBe 8

        val again = buy(product)
        tell(Subject.INVOICE, desk.provider.month(again, "in_2").value)
        // This is news of an earlier farewell: Ana came back since.
        desk.credits.left(desk.tenant, ana.person, again.at)
        desk.memberships
            .getValue(again.id)
            .subscription.ending shouldBe false
        desk.credits.left(desk.tenant, ana.person, again.at.plusSeconds(1))
        desk.memberships.values.map { it.subscription.ending } shouldContainExactly listOf(true, true)
        desk.provider.change(
            desk.memberships
                .getValue(again.id)
                .subscription.ref,
        ) { copy(status = SubscriptionStatus.ENDED) }
        tell(Subject.SUBSCRIPTION, "sub_${again.id}")
        desk.memberships
            .getValue(again.id)
            .subscription.status shouldBe SubscriptionStatus.ENDED
    }

    @Test
    fun `staff give credits once per key and see them`() {
        val key = desk.key()
        repeat(2) { desk.credits.give(desk.owner, key, ana.person, 3, 30) shouldBe Outcome.success(Unit) }
        desk.credits.of(desk.owner, ana.person).map { it.balance to it.lines.size } shouldBe Outcome.success(3 to 1)
        desk.credits.give(desk.owner, key, ana.person, 4, 30) shouldBe Outcome.failure(Refusal.KEY_REUSED)
    }

    private fun report() =
        desk.office
            .reconcile(desk.owner, Instant.EPOCH, desk.time.now() + Duration.ofDays(1))
            .getOrNull()
            .shouldNotBeNull()

    @Test
    fun `the books take in what was missed and name what still differs`() {
        val purchase = pack()
        desk.provider.paid(purchase)
        val member = buy(sell(Offer.Membership(8)), desk.owner)
        desk.provider.month(member, "in_2")
        report() shouldBe Report(invoices = 2, cents = 10_000, repaired = 2, findings = emptyList())
        balance() shouldBe 10
        balance(desk.owner) shouldBe 8
        desk.purchases.getValue(purchase.id).isRefundable shouldBe true
        report().repaired shouldBe 0
        desk.provider.invoices.remove(InvoiceRef("in_2"))
        report().findings shouldContainExactly listOf(Finding(InvoiceRef("in_2"), Difference.MISSING_THERE))
        desk.account = null
        desk.office.reconcile(desk.owner, Instant.EPOCH, Instant.MAX) shouldBe Outcome.failure(Refusal.CANNOT_SELL)
    }
}
