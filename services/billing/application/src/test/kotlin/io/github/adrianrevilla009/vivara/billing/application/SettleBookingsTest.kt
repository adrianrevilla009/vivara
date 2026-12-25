package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.BookingId
import io.github.adrianrevilla009.vivara.billing.domain.BookingPaymentState.CLOSED
import io.github.adrianrevilla009.vivara.billing.domain.BookingPaymentState.DECLINED
import io.github.adrianrevilla009.vivara.billing.domain.BookingPaymentState.PAID
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class SettleBookingsTest {
    private val desk = Desk()
    private val ana = desk.person()
    private val booking = BookingId(UUID.randomUUID())

    private fun give(
        credits: Int,
        days: Int = 30,
    ) = desk.credits.give(desk.owner, desk.key(), ana.person, credits, days)

    private fun pay(credits: Int = 2) = desk.bookings.pay(desk.tenant, booking, ana.person, credits)

    private fun release() = desk.bookings.release(desk.tenant, booking, ana.person)

    private fun balance() = desk.credits.mine(ana).balance

    @Test
    fun `a request that comes twice is paid once and answered twice`() {
        give(5)
        pay()
        pay()
        balance() shouldBe 3
        desk.answers.map { it.state } shouldContainExactly listOf(PAID, PAID)
    }

    @Test
    fun `a program with a key gives credits when it may`() {
        val key = desk.owner.copy(actor = Actor.Key(ActorId.new()))
        desk.credits.give(key, desk.key(), ana.person, 3, 30) shouldBe Outcome.success(Unit)
        balance() shouldBe 3
        desk.credits.give(key.copy(permissions = emptySet()), desk.key(), ana.person, 3, 30) shouldBe
            Outcome.failure(Refusal.NOT_ALLOWED)
    }

    @Test
    fun `without enough credits nothing is taken, and credits that come later do not change the answer`() {
        give(1)
        pay()
        balance() shouldBe 1
        give(5)
        pay()
        balance() shouldBe 6
        desk.answers.map { it.state } shouldContainExactly listOf(DECLINED, DECLINED)
    }

    @Test
    fun `released credits come back once`() {
        give(5)
        pay()
        release()
        release()
        balance() shouldBe 5
        pay()
        balance() shouldBe 5
        desk.answers.map { it.state } shouldContainExactly listOf(PAID, CLOSED)
    }

    @Test
    fun `a release that overtakes the request keeps it from being paid`() {
        give(5)
        release()
        pay()
        balance() shouldBe 5
        desk.answers.map { it.state } shouldContainExactly listOf(CLOSED)
    }

    @Test
    fun `credits that would have run out meanwhile come back with time to use them`() {
        give(1, days = 1)
        give(1, days = 30)
        pay()
        desk.time.advance(Duration.ofDays(2))
        release()
        balance() shouldBe 2
        desk.credits
            .mine(ana)
            .lots
            .map { it.expiresAt } shouldContainExactly
            listOf(desk.time.now() + Duration.ofDays(28), desk.time.now() + Duration.ofDays(14))
    }
}
