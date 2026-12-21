package io.github.adrianrevilla009.vivara.platform.kernel.money

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.Currency

class MoneyTest {
    private fun eur(amount: String) = Money.of(BigDecimal(amount), "EUR")

    @Test
    fun `stores minor units and exposes the amount at the currency scale`() {
        val money = eur("12.5")
        money.minorUnits shouldBe 1250
        money.amount shouldBe BigDecimal("12.50")
        money.toString() shouldBe "12.50 EUR"
        Money.of(BigDecimal("1500"), "JPY").minorUnits shouldBe 1500
    }

    @Test
    fun `adds, subtracts, multiplies and negates exactly`() {
        (eur("0.10") + eur("0.20")) shouldBe eur("0.30")
        (eur("1.00") - eur("2.50")) shouldBe eur("-1.50")
        (eur("19.99") * 3) shouldBe eur("59.97")
        (-eur("5")) shouldBe eur("-5")
    }

    @Test
    fun `compares amounts in the same currency`() {
        (eur("1.00") < eur("1.01")).shouldBeTrue()
        eur("0").isZero().shouldBeTrue()
        eur("-0.01").isNegative().shouldBeTrue()
        eur("0.01").isNegative().shouldBeFalse()
        Money.zero("EUR") shouldBe eur("0.00")
    }

    @Test
    fun `refuses to mix currencies`() {
        val usd = Money.of(BigDecimal("1"), "USD")
        shouldThrow<IllegalArgumentException> { eur("1") + usd }
        shouldThrow<IllegalArgumentException> { eur("1") - usd }
        shouldThrow<IllegalArgumentException> { eur("1") < usd }
    }

    @Test
    fun `refuses amounts finer than the minor unit`() {
        shouldThrow<IllegalArgumentException> { eur("0.001") }
        shouldThrow<IllegalArgumentException> { Money.of(BigDecimal("1.5"), "JPY") }
    }

    @Test
    fun `refuses currencies without a minor unit and overflow`() {
        shouldThrow<IllegalArgumentException> { Money(1, Currency.getInstance("XXX")) }
        shouldThrow<ArithmeticException> { Money(Long.MAX_VALUE, Currency.getInstance("EUR")) + eur("0.01") }
    }
}
