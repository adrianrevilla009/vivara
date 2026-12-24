package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import io.github.adrianrevilla009.vivara.billing.application.ProviderFailure
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.billing.domain.InvoiceRef
import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.Offer
import io.github.adrianrevilla009.vivara.billing.domain.PaymentRef
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.ProductName
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionRef
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import java.time.Instant
import java.util.UUID

/**
 * Every request against Stripe's own mock server, which refuses what the published
 * description of the API does not allow. It answers with samples, so what the answers
 * mean is tested with the stand-in (`BillingServiceTest`).
 */
class StripeTest {
    private val tenant = TenantId.new()
    private val account = AccountRef("acct_1")

    private fun purchase(offer: Offer) =
        Purchase(
            PurchaseId(UUID.randomUUID()),
            ActorId.new(),
            ProductName("Yoga"),
            Money(5_000),
            offer,
            Instant.now(),
            payment = PaymentRef("pi_1"),
        )

    @Test
    fun `requests are those of the published API`() {
        val accounts = StripeAccounts(stripe, properties)
        accounts.open(tenant).ref.value shouldNotBe ""
        accounts.onboarding(account).scheme shouldBe "https"
        accounts.read(account).ref shouldBe account

        val checkout = StripeCheckout(stripe, properties)
        checkout.purchase(tenant, account, purchase(Offer.Pack(10, 90))).ref.value shouldNotBe ""
        checkout.purchase(tenant, account, purchase(Offer.Membership(8)))
        checkout.plan(tenant, Plan.GROWTH, trial = true, "$tenant:key-0001")

        val changes = StripeChanges(stripe)
        changes.refund(account, purchase(Offer.Pack(10, 90)))
        changes.end(account, SubscriptionRef("sub_1")).status shouldBe SubscriptionStatus.ACTIVE
        changes.stop(null, SubscriptionRef("sub_1"))
        changes.switch(SubscriptionRef("sub_1"), Plan.UNLIMITED)

        val facts = StripeFacts(stripe)
        facts.checkout(account, "cs_1").purchase shouldBe null
        facts.subscription(account, SubscriptionRef("sub_1")).tenant shouldBe null
        facts.invoice(account, InvoiceRef("in_1")).ref shouldBe InvoiceRef("in_1")
        facts.refunded(account, "ch_1") shouldBe null
        facts.paidInvoices(account, Instant.EPOCH, Instant.now()).size shouldBe 1
    }

    @Test
    fun `no key of the live mode is taken and none is printed`() {
        shouldThrow<IllegalArgumentException> { properties.copy(apiKey = "sk_live_1") }
        shouldThrow<IllegalArgumentException> { properties.copy(apiKey = "rk_live_1") }
        "$properties".contains("sk_test") shouldBe false
    }

    @Test
    fun `when nobody answers the failure says so`() {
        val away = StripeFacts(Stripe(properties.copy(apiBase = "http://localhost:1")))
        shouldThrow<ProviderFailure> { away.refunded(account, "ch_1") }
    }

    private companion object {
        const val PORT = 12_111
        val mock = GenericContainer("stripe/stripe-mock:v0.198.0").withExposedPorts(PORT).apply { start() }
        val properties =
            StripeProperties(
                apiKey = "sk_test_1",
                platformSecret = "whsec_1",
                accountsSecret = "whsec_2",
                apiBase = "http://${mock.host}:${mock.getMappedPort(PORT)}",
                feePercent = 1,
                appUrl = "https://app.test",
            )
        val stripe = Stripe(properties)

        @JvmStatic
        @AfterAll
        fun close() = mock.close()
    }
}
