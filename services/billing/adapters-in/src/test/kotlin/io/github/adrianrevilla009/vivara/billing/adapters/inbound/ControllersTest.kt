package io.github.adrianrevilla009.vivara.billing.adapters.inbound

import io.github.adrianrevilla009.vivara.billing.application.CheckBooks
import io.github.adrianrevilla009.vivara.billing.application.KeepCredits
import io.github.adrianrevilla009.vivara.billing.application.Message
import io.github.adrianrevilla009.vivara.billing.application.ProviderFailure
import io.github.adrianrevilla009.vivara.billing.application.Refusal
import io.github.adrianrevilla009.vivara.billing.application.RunAccount
import io.github.adrianrevilla009.vivara.billing.application.SellProducts
import io.github.adrianrevilla009.vivara.billing.application.Subject
import io.github.adrianrevilla009.vivara.billing.application.TakeNews
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.mock.web.MockHttpServletRequest
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** What is refused before a use case hears of it. The answers themselves are tested in `BillingServiceTest`. */
class ControllersTest {
    private val sell = mockk<SellProducts>()
    private val keep = mockk<KeepCredits>()
    private val run = mockk<RunAccount>()
    private val check = mockk<CheckBooks>()
    private val take = mockk<TakeNews>(relaxed = true)
    private val shop = ShopController(sell)
    private val credits = CreditsController(keep)
    private val money = MoneyController(run, check)
    private val stripe = StripeController(take, SigningSecrets("ours", "theirs"))
    private val context = RequestContext(TenantId.new(), Actor.User(ActorId.new()))
    private val key = "key-0001"

    private fun pointer(call: () -> Unit) = shouldThrow<ValidationException> { call() }.violations.single().pointer

    @ParameterizedTest
    @CsvSource(
        "/name, '', 500, PACK, 10, 90",
        "/cents, Yoga, 49, PACK, 10, 90",
        "/cents, Yoga, 1000001, PACK, 10, 90",
        "/offer/kind, Yoga, 500, GIFT, 10, 90",
        "/offer/credits, Yoga, 500, PACK, , 90",
        "/offer/credits, Yoga, 500, PACK, 501, 90",
        "/offer/validDays, Yoga, 500, PACK, 10, 731",
        "/offer/credits, Yoga, 500, MEMBERSHIP, 0, ",
    )
    @Suppress("LongParameterList") // the columns of the table
    fun `a product that makes no sense is refused`(
        field: String,
        name: String,
        cents: Long,
        kind: String,
        amount: Int?,
        days: Int?,
    ) {
        pointer {
            shop.add(context, key, ProductRequest(name, cents, OfferBody(kind, amount, days)))
        } shouldBe field
    }

    @Test
    fun `missing fields are named`() {
        pointer { shop.add(context, key, ProductRequest("Yoga", 500, null)) } shouldBe "/offer"
        pointer { shop.buy(context, key, PurchaseRequest(null)) } shouldBe "/productId"
        pointer { credits.give(context, UUID.randomUUID(), key, GiveRequest(0, 1)) } shouldBe "/credits"
        pointer { credits.give(context, UUID.randomUUID(), key, GiveRequest(1, 0)) } shouldBe "/validDays"
        pointer { money.choose(context, key, PlanRequest("GOLD")) } shouldBe "/plan"
        shouldThrow<PlatformException> { shop.buy(context, "short", PurchaseRequest(UUID.randomUUID())) }
    }

    @ParameterizedTest
    @CsvSource(
        "/from, 2026-06-01, 2026-06-02T00:00:00Z",
        "/to, 2026-06-01T00:00:00Z, 2026-06-01T02:00:00+02:00",
        "/to, 2026-06-01T00:00:00Z, 2026-09-02T00:00:00Z",
    )
    fun `a period has an order and a length`(
        field: String,
        from: String,
        to: String,
    ) {
        pointer { money.reconcile(context, PeriodRequest(from, to)) } shouldBe field
    }

    @ParameterizedTest
    @CsvSource("0", "101")
    fun `a page has a size`(limit: Int) {
        shouldThrow<PlatformException> { money.purchases(context, null, limit) }
    }

    @ParameterizedTest
    @EnumSource(Refusal::class)
    fun `every refusal has a problem of its own`(refusal: Refusal) {
        every { sell.archive(any(), any()) } returns Outcome.failure(refusal)
        val shown = shouldThrow<PlatformException> { shop.archive(context, UUID.randomUUID()) }.code
        Refusal.entries.filter { problem(it).code == shown } shouldContainExactly listOf(refusal)
    }

    private fun sign(
        body: String,
        secret: String,
    ): String {
        val at = System.currentTimeMillis() / 1000
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }
        return "t=$at,v1=" + mac.doFinal("$at.$body".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun event(
        type: String,
        account: String? = "acct_1",
    ): String {
        val of = account?.let { """"account":"$it",""" }.orEmpty()
        return """{"id":"evt_1","type":"$type",$of"data":{"object":{"id":"obj_1"}}}"""
    }

    private fun receive(
        body: String,
        secret: String = "theirs",
    ) = stripe.receive(sign(body, secret), request(body))

    private fun request(body: String) = MockHttpServletRequest().apply { setContent(body.toByteArray()) }

    @Test
    fun `messages of Stripe say what to look at`() {
        val heard = mutableListOf<Message>()
        every { take.take(capture(heard)) } returns Unit
        listOf(
            "invoice.paid",
            "checkout.session.completed",
            "customer.subscription.deleted",
            "account.updated",
            "charge.refunded",
        ).forEach { receive(event(it)) }
        heard.map { it.subject } shouldContainExactly
            listOf(Subject.INVOICE, Subject.CHECKOUT, Subject.SUBSCRIPTION, Subject.ACCOUNT, Subject.CHARGE)
        heard.first() shouldBe Message("evt_1", Subject.INVOICE, "obj_1", AccountRef("acct_1"))
        receive(event("invoice.paid", account = null), "ours")
        heard.last().account shouldBe null
    }

    @Test
    fun `other messages are taken and forgotten`() {
        receive(event("customer.created"))
        confirmVerified(take)
    }

    @Test
    fun `each secret only proves messages of its own endpoint, unless both are the same`() {
        listOf(event("invoice.paid", account = null) to "theirs", event("invoice.paid") to "ours")
            .forEach { (body, secret) ->
                shouldThrow<PlatformException> { receive(body, secret) }.code.category.httpStatus shouldBe 400
            }
        confirmVerified(take)
        val same = StripeController(take, SigningSecrets("one", "one"))
        listOf(null, "acct_1").forEach { account ->
            val body = event("invoice.paid", account)
            same.receive(sign(body, "one"), request(body))
            verify(exactly = 1) { take.take(match { it.account?.value == account }) }
        }
    }

    @Test
    fun `a message that is no message or far too long is refused`() {
        listOf("{", "x".repeat(600_000)).forEach { body ->
            shouldThrow<PlatformException> { receive(body) }.code.category.httpStatus shouldBe 400
        }
        confirmVerified(take)
    }

    @Test
    fun `an unsigned message is refused, and one that could not be taken in is asked for again`() {
        val body = event("invoice.paid")
        shouldThrow<PlatformException> { receive(body, "guess") }.code.category.httpStatus shouldBe 400
        shouldThrow<PlatformException> { stripe.receive("nonsense", request(body)) }.code.category.httpStatus shouldBe
            400
        verify(exactly = 0) { take.take(any()) }
        every { take.take(any()) } throws ProviderFailure("Away")
        shouldThrow<PlatformException> { receive(body) }.code.category.httpStatus shouldBe 503
    }

    @Test
    fun `secrets are never empty and never printed`() {
        shouldThrow<IllegalArgumentException> { SigningSecrets("", "theirs") }
        shouldThrow<IllegalArgumentException> { SigningSecrets("ours", " ") }
        "${SigningSecrets("ours", "theirs")}" shouldNotContain "ours"
    }
}
