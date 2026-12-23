package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import io.github.adrianrevilla009.vivara.billing.application.Account
import io.github.adrianrevilla009.vivara.billing.application.Accounts
import io.github.adrianrevilla009.vivara.billing.application.BookingPayments
import io.github.adrianrevilla009.vivara.billing.application.CommandLog
import io.github.adrianrevilla009.vivara.billing.application.Invoices
import io.github.adrianrevilla009.vivara.billing.application.Ledger
import io.github.adrianrevilla009.vivara.billing.application.Memberships
import io.github.adrianrevilla009.vivara.billing.application.News
import io.github.adrianrevilla009.vivara.billing.application.Products
import io.github.adrianrevilla009.vivara.billing.application.ProviderFailure
import io.github.adrianrevilla009.vivara.billing.application.Purchases
import io.github.adrianrevilla009.vivara.billing.application.Refusal
import io.github.adrianrevilla009.vivara.billing.application.TenantPlans
import io.github.adrianrevilla009.vivara.billing.application.Trail
import io.github.adrianrevilla009.vivara.billing.application.Work
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.Booked
import io.github.adrianrevilla009.vivara.billing.domain.BookingId
import io.github.adrianrevilla009.vivara.billing.domain.BookingPayment
import io.github.adrianrevilla009.vivara.billing.domain.BookingPaymentState
import io.github.adrianrevilla009.vivara.billing.domain.CheckoutRef
import io.github.adrianrevilla009.vivara.billing.domain.EntryKind
import io.github.adrianrevilla009.vivara.billing.domain.Invoice
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceStatus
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
import io.github.adrianrevilla009.vivara.billing.domain.Wallet
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.dao.DuplicateKeyException
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** What only the database can promise. The rest of the stores is used by `BillingServiceTest`. */
@Suppress("LongParameterList") // one per port under test
@SpringBootTest(
    classes = [StoresTest.App::class],
    properties = [
        "spring.flyway.locations=classpath:db/platform,classpath:db/migration",
        "vivara.stripe.api-key=sk_test_1",
        "vivara.stripe.platform-secret=whsec_1",
        "vivara.stripe.accounts-secret=whsec_2",
        "vivara.stripe.fee-percent=1",
        "vivara.stripe.app-url=https://app.test",
    ],
)
class StoresTest
    @Autowired
    constructor(
        private val work: Work,
        private val ledger: Ledger,
        private val accounts: Accounts,
        private val purchases: Purchases,
        private val products: Products,
        private val memberships: Memberships,
        private val invoices: Invoices,
        private val plans: TenantPlans,
        private val payments: BookingPayments,
        private val news: News,
        private val trail: Trail,
        private val log: CommandLog,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @ComponentScan
        class App

        private val tenant = TenantId.new()
        private val ana = ActorId.new()
        private val now = Instant.parse("2026-06-01T10:00:00Z")

        private fun <T : Any> run(work: () -> T) = this.work.run(tenant, work)

        private fun grant(
            credits: Int,
            expiresAt: Instant?,
            lot: LotId = LotId(UuidV7.generate()),
        ) = run { ledger.post(ana, Wallet.grant(lot, credits, expiresAt, "test"), now) }

        @Test
        fun `ten bookings at once spend no credit twice`() {
            grant(2, now + Duration.ofDays(1))
            grant(1, null)
            val spend =
                Callable {
                    run {
                        ledger.lock(tenant, ana)
                        val posting = Wallet(ledger.lots(ana)).spend(1, "booking:${UuidV7.generate()}", now)
                        posting?.let { ledger.post(ana, it, now) }
                        posting != null
                    }
                }
            val paid = Executors.newVirtualThreadPerTaskExecutor().use { it.invokeAll(List(10) { spend }) }
            paid.count { it.get() } shouldBe 3
            run { ledger.lots(ana) } shouldBe emptyList()
        }

        @Test
        fun `what the provider says is taken in one after another`() {
            var inside = 0
            var most = 0
            val look =
                Callable {
                    work.withProvider(tenant) {
                        most = maxOf(most, ++inside)
                        Thread.sleep(20)
                        inside--
                    }
                }
            Executors.newVirtualThreadPerTaskExecutor().use { it.invokeAll(List(8) { look }) }.forEach { it.get() }
            most shouldBe 1
        }

        @Test
        fun `who waits too long for the provider tries again later, another tenant does not wait`() {
            work.withProvider(tenant) {
                Executors.newVirtualThreadPerTaskExecutor().use { others ->
                    val same = others.submit(Callable { runCatching { work.withProvider(tenant) { 1 } } })
                    others.submit(Callable { work.withProvider(TenantId.new()) { 1 } }).get() shouldBe 1
                    val failure = same.get().exceptionOrNull() as ProviderFailure
                    failure.isTemporary shouldBe true
                }
            }
        }

        @Test
        fun `what people have is their own`() {
            val ben = ActorId.new()
            grant(3, null)
            val bought = purchase(Offer.Membership(8))
            val active = Subscription(SubscriptionRef("sub_$tenant"), SubscriptionStatus.ACTIVE, false, now)
            val invoice =
                Invoice(InvoiceRef("in_$tenant"), ana, null, Money(500), InvoiceStatus.PAID, null, null, now)
            run {
                purchases.save(bought)
                memberships.save(Membership(bought.id, ana, bought.name, 8, active, null))
                invoices.save(invoice, 8, bought.id)
            }
            run { listOf(ledger.lots(ana), ledger.newest(ana, 5), memberships.of(ana), invoices.of(ana, 5)) }
                .map { it.size } shouldContainExactly listOf(1, 1, 1, 1)
            run { listOf(ledger.lots(ben), ledger.newest(ben, 5), memberships.of(ben), invoices.of(ben, 5)) }
                .flatten() shouldBe emptyList()
        }

        @Test
        fun `the same reason counts once for a lot`() {
            val lot = LotId(UuidV7.generate())
            grant(1, null, lot)
            shouldThrow<DuplicateKeyException> { grant(1, null, lot) }
            run { ledger.entries("test", EntryKind.GRANT) }.map { it.credits } shouldContainExactly listOf(1)
        }

        @Test
        fun `credits that ran out are found for every tenant until they are written off`() {
            grant(1, now)
            work.withExpiredCredits(now) shouldContain (tenant to ana)
            work.withExpiredCredits(now - Duration.ofSeconds(1)) shouldNotContain (tenant to ana)
            run {
                ledger.lock(tenant, ana)
                ledger.post(ana, Wallet(ledger.lots(ana)).expire(now), now)
            }
            work.withExpiredCredits(now) shouldNotContain (tenant to ana)
        }

        @Test
        fun `an account belongs to one tenant and is not replaced`() {
            val ref = AccountRef("acct_$tenant")
            run { accounts.save(Account(ref, takesMoney = false)) }
            run { accounts.save(Account(AccountRef("acct_other"), takesMoney = true)) }
            run { checkNotNull(accounts.current()) } shouldBe Account(ref, takesMoney = false)
            accounts.ownerOf(ref) shouldBe tenant
            accounts.ownerOf(AccountRef("acct_other")) shouldBe null
            shouldThrow<DuplicateKeyException> { work.run(TenantId.new()) { accounts.save(Account(ref, true)) } }
        }

        @Test
        fun `purchases come newest first, page by page, without those nobody paid`() {
            val all =
                List(4) {
                    val id = PurchaseId(UuidV7.generate())
                    Purchase(id, ana, ProductName("Yoga"), Money(500), Offer.Membership(null), now)
                }.sortedBy { "${it.id}" }
            run { all.forEach(purchases::save) }
            run { all.dropLast(1).forEach { purchases.save(it.paid(PaymentRef("pi_${it.id}"))) } }
            val first = run { purchases.newest(null, 2) }
            first.map { it.id } shouldContainExactly listOf(all[2].id, all[1].id)
            run { purchases.newest(first.last().id, 2) }.map { it.id } shouldContainExactly listOf(all[0].id)
            run { checkNotNull(purchases.paidWith(PaymentRef("pi_${all[0].id}"))) }.id shouldBe all[0].id
        }

        private fun purchase(offer: Offer = Offer.Pack(10, 90)) =
            Purchase(PurchaseId(UuidV7.generate()), ana, ProductName("Yoga"), Money(500), offer, now)

        @Test
        fun `what is sold is kept as it was agreed`() {
            val pack = Product(ProductId(UuidV7.generate()), ProductName("Ten"), Money(900), Offer.Pack(10, 90))
            val month = Product(ProductId(UuidV7.generate()), ProductName("Month"), Money(500), Offer.Membership(null))
            run { listOf(pack, month).forEach(products::save) }
            run { products.sold() } shouldContainExactly listOf(month, pack)
            run { products.save(pack.copy(archived = true)) }
            run { products.sold() } shouldContainExactly listOf(month)
            run { checkNotNull(products.find(pack.id)) }.archived shouldBe true
            val bought = purchase()
            listOf(bought, bought.copy(checkout = CheckoutRef("cs_1")).paid(PaymentRef("pi_$tenant"))).forEach {
                run { purchases.save(it) }
                run { checkNotNull(purchases.find(bought.id)) } shouldBe it
            }
        }

        @Test
        fun `memberships and plans follow their subscriptions`() {
            val bought = purchase(Offer.Membership(8))
            val active = Subscription(SubscriptionRef("sub_1"), SubscriptionStatus.ACTIVE, false, now)
            val ended = active.copy(status = SubscriptionStatus.ENDED, ending = true, periodEnd = null)
            val membership = Membership(bought.id, ana, bought.name, 8, active, null)
            run { purchases.save(bought) }
            listOf(membership, membership.copy(subscription = ended, paidUntil = now)).forEach {
                run { memberships.save(it) }
                run { checkNotNull(memberships.find(bought.id)) } shouldBe it
                run { memberships.of(ana) } shouldContainExactly listOf(it)
            }
            listOf(TenantPlan(Plan.GROWTH, active), TenantPlan(Plan.UNLIMITED, ended)).forEach {
                run { plans.save(it) }
                run { checkNotNull(plans.current()) } shouldBe it
            }
        }

        @Test
        fun `the books know what each paid invoice should have brought`() {
            val bought = purchase()
            val ref = InvoiceRef("in_${bought.id}")
            val open = Invoice(ref, ana, null, Money(500), InvoiceStatus.OPEN, null, null, now)
            val ours = open.copy(ref = InvoiceRef("in_ours_${bought.id}"), person = null, status = InvoiceStatus.PAID)
            run {
                purchases.save(bought)
                invoices.save(open, 10, bought.id)
                invoices.save(ours, 0, null)
            }
            run { invoices.booked(now, now.plusSeconds(1)) } shouldBe emptyList()
            val paid = open.copy(number = "V-1", status = InvoiceStatus.PAID, page = "https://a", pdf = "https://b")
            run { invoices.save(paid, 10, bought.id) }
            run { checkNotNull(invoices.find(ref)) } shouldBe paid
            run { invoices.of(ana, 5) + invoices.of(null, 5) } shouldContainExactly listOf(paid, ours)
            run { invoices.ofPurchase(bought.id) } shouldContainExactly listOf(ref)
            run { invoices.booked(now, now.plusSeconds(1)) } shouldContainExactly listOf(Booked(ref, Money(500), 10, 0))
            run { ledger.post(ana, Wallet.grant(LotId(UuidV7.generate()), 10, null, "invoice:${ref.value}"), now) }
            run { invoices.booked(now, now.plusSeconds(1)) }.single().creditsGranted shouldBe 10
            run { invoices.booked(now.plusSeconds(1), now.plusSeconds(2)) } shouldBe emptyList()
        }

        @Test
        fun `lines of the ledger lead to their lots, empty ones too`() {
            grant(10, now)
            run { ledger.newest(ana, 1) }.single().at shouldBe now
            val granted = run { ledger.entries("test", EntryKind.GRANT) }
            run { ledger.lotsOf(granted) }.single().left shouldBe 10
            run { ledger.post(ana, Wallet(ledger.lots(ana)).expire(now), now) }
            run { ledger.lotsOf(granted) }.single().left shouldBe 0
            run { ledger.lotsOf(emptyList()) } shouldBe emptyList()
        }

        @Test
        fun `a booking keeps how it was paid`() {
            val payment = BookingPayment(BookingId(UuidV7.generate()), ana, BookingPaymentState.PAID)
            listOf(payment, payment.copy(state = BookingPaymentState.CLOSED)).forEach {
                run { payments.save(it) }
                run { checkNotNull(payments.find(payment.booking)) } shouldBe it
            }
            run { trail.record(tenant, Actor.User(ana), "credits.given", "person" to "$ana", emptyMap()) }
        }

        @Test
        fun `messages and commands are taken once`() {
            run { listOf(news.isNew("evt_$tenant"), news.isNew("evt_$tenant")) } shouldContainExactly
                listOf(true, false)
            val key = IdempotencyKey("key-0001")

            fun once(what: String) =
                run { log.once(tenant, key, Fingerprint.of(Actor.User(ana), what)) { Outcome.success("$tenant") } }
            once("buy") shouldBe Outcome.success("$tenant")
            once("buy") shouldBe Outcome.success("$tenant")
            once("sell") shouldBe Outcome.failure(Refusal.KEY_REUSED)
        }

        private companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
