package io.github.adrianrevilla009.vivara.billing.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

class WalletTest {
    private val now = Instant.parse("2026-12-01T10:00:00Z")
    private val day = Duration.ofDays(1)
    private val forever = Lot(LotId(UUID.randomUUID()), 3, null)
    private val soon = Lot(LotId(UUID.randomUUID()), 2, now + day)
    private val later = Lot(LotId(UUID.randomUUID()), 4, now + day.multipliedBy(9))
    private val over = Lot(LotId(UUID.randomUUID()), 5, now)
    private val wallet = Wallet(listOf(forever, over, later, soon))

    @Test
    fun `what has expired does not count`() {
        wallet.balance(now) shouldBe 9
        wallet.balance(now + day) shouldBe 7
    }

    @Test
    fun `what expires first is spent first`() {
        wallet
            .spend(7, "booking", now)
            .shouldNotBeNull()
            .entries
            .map { it.lot to it.credits } shouldContainExactly
            listOf(soon.id to -2, later.id to -4, forever.id to -1)
        wallet
            .spend(2, "booking", now)
            .shouldNotBeNull()
            .entries
            .map { it.lot } shouldContainExactly listOf(soon.id)
    }

    @Test
    fun `nobody spends more than there is`() {
        wallet.spend(10, "booking", now).shouldBeNull()
        Wallet(emptyList()).spend(1, "booking", now).shouldBeNull()
        shouldThrow<IllegalArgumentException> { wallet.spend(0, "booking", now) }
    }

    @Test
    fun `credits come back where they were, or for some days more when their time has run out`() {
        val spent = wallet.spend(3, "booking", now).shouldNotBeNull().entries
        wallet.refund(spent, "booking", now) { error("not needed") }.entries.map { it.lot to it.credits } shouldBe
            listOf(soon.id to 2, later.id to 1)

        val fresh = LotId(UUID.randomUUID())
        val late = wallet.refund(spent, "booking", now + day) { fresh }
        late.entries.map { it.lot to it.credits } shouldBe listOf(later.id to 1, fresh to 2)
        late.lots shouldBe listOf(Lot(fresh, 0, now + day + Wallet.TIME_TO_USE_AGAIN))
    }

    @Test
    fun `only what is over is written off, and only what is left is revoked`() {
        wallet.expire(now).entries shouldBe listOf(Entry(over.id, EntryKind.EXPIRE, -5, "expired"))
        wallet.revoke(later.id, "refund").entries shouldBe listOf(Entry(later.id, EntryKind.REVOKE, -4, "refund"))
        Wallet(listOf(later.copy(left = 0))).revoke(later.id, "refund").entries.shouldBeEmpty()
    }

    @Test
    fun `a grant opens a lot`() {
        val granted = Wallet.grant(soon.id, 2, soon.expiresAt, "invoice")
        granted.entries.single() shouldBe Entry(soon.id, EntryKind.GRANT, 2, "invoice")
        granted.lots.single() shouldBe soon.copy(left = 0)
        shouldThrow<IllegalArgumentException> { Wallet.grant(soon.id, 0, null, "nothing") }
    }
}
