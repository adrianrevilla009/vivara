package io.github.adrianrevilla009.vivara.billing.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

class BillingTest {
    private val now = Instant.parse("2026-12-01T10:00:00Z")
    private val pack = Offer.Pack(10, 90)
    private val payment = PaymentRef("pi_1")
    private val purchase =
        Purchase(PurchaseId(UUID.randomUUID()), ActorId.new(), ProductName("Ten classes"), Money(9_000), pack, now)

    @Test
    fun `money is counted in cents`() {
        Money(1_050).percent(1) shouldBe Money(11)
        Money(1_049).percent(1) shouldBe Money(10)
        (Money(2) > Money(1)) shouldBe true
        shouldThrow<IllegalArgumentException> { Money(-1) }
    }

    @Test
    fun `offers and prices have limits`() {
        fun product(price: Long) = Product(ProductId(UUID.randomUUID()), ProductName("Pack"), Money(price), pack)
        product(50).archived shouldBe false
        listOf(49L, 1_000_001L).forEach { shouldThrow<IllegalArgumentException> { product(it) } }
        listOf(0 to 1, 501 to 1, 1 to 0, 1 to 731).forEach { (credits, days) ->
            shouldThrow<IllegalArgumentException> { Offer.Pack(credits, days) }
        }
        shouldThrow<IllegalArgumentException> { Offer.Membership(0) }
        listOf("", " x", "x".repeat(81)).forEach { shouldThrow<IllegalArgumentException> { ProductName(it) } }
        pack.expiry(now) shouldBe now + Duration.ofDays(90)
    }

    @Test
    fun `the limits themselves are allowed`() {
        listOf(1 to 1, 500 to 730).forEach { (credits, days) ->
            Offer.Pack(credits, days).run { this.credits to validDays } shouldBe (credits to days)
            Offer.Membership(credits).monthlyCredits shouldBe credits
        }
        listOf("x", "x".repeat(80)).forEach { "${ProductName(it)}" shouldBe it }
        listOf(50L, 1_000_000L).forEach { cents ->
            val product =
                Product(ProductId(UUID.randomUUID()), ProductName("Pack"), Money(cents), pack, archived = true)
            product.run { price.cents to archived } shouldBe (cents to true)
        }
        Money.FREE.cents shouldBe 0
    }

    @Test
    fun `news about a purchase may come in any order`() {
        purchase.paid(null).paid(payment) shouldBe purchase.paid(payment).paid(null)
        purchase.paid(payment).expired().state shouldBe PurchaseState.PAID
        purchase.expired().paid(payment).state shouldBe PurchaseState.PAID
        purchase
            .paid(payment)
            .refunded()
            .paid(payment)
            .state shouldBe PurchaseState.REFUNDED
    }

    @Test
    fun `only a paid pack is paid back`() {
        purchase.isRefundable shouldBe false
        purchase.paid(null).isRefundable shouldBe false
        purchase.paid(payment).isRefundable shouldBe true
        purchase.paid(payment).refunded().isRefundable shouldBe false
        purchase.copy(offer = Offer.Membership(null)).paid(payment).isRefundable shouldBe false
    }

    @Test
    fun `an unlimited membership covers classes while it is paid`() {
        val active = Subscription(SubscriptionRef("sub_1"), SubscriptionStatus.ACTIVE, false, now)
        val unlimited = Membership(purchase.id, purchase.person, purchase.name, null, active, null)
        unlimited.coversEverything(now) shouldBe false
        val paid = unlimited.paid(now + Duration.ofDays(30)).paid(now)
        paid.coversEverything(now) shouldBe true
        paid.coversEverything(now + Duration.ofDays(30)) shouldBe false
        paid.copy(monthlyCredits = 8).coversEverything(now) shouldBe false
    }

    @Test
    fun `a tenant keeps its plan until the subscription ends`() {
        fun plan(status: SubscriptionStatus) =
            TenantPlan(Plan.GROWTH, Subscription(SubscriptionRef("sub_1"), status, false, now)).inForce
        plan(SubscriptionStatus.ACTIVE) shouldBe Plan.GROWTH
        plan(SubscriptionStatus.PAST_DUE) shouldBe Plan.GROWTH
        plan(SubscriptionStatus.ENDED) shouldBe Plan.STARTER
        Plan.entries.filter { it.isFree } shouldBe listOf(Plan.STARTER)
    }

    @Test
    fun `books that agree have no findings, and each difference is named`() {
        fun booked(
            name: String,
            cents: Long = 100,
            granted: Int = 5,
        ) = Booked(InvoiceRef(name), Money(cents), 5, granted)
        reconcile(mapOf(InvoiceRef("a") to Money(100)), listOf(booked("a"))).shouldBeEmpty()
        val provider = listOf("a", "b", "c", "new").associate { InvoiceRef(it) to Money(100) }
        reconcile(provider, listOf(booked("a"), booked("b", 90), booked("c", granted = 4), booked("gone"))) shouldBe
            listOf(
                Finding(InvoiceRef("new"), Difference.MISSING_HERE),
                Finding(InvoiceRef("b"), Difference.AMOUNT),
                Finding(InvoiceRef("c"), Difference.CREDITS),
                Finding(InvoiceRef("gone"), Difference.MISSING_THERE),
            )
    }
}
