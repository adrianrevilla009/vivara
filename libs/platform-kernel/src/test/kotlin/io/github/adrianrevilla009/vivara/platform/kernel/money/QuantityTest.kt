package io.github.adrianrevilla009.vivara.platform.kernel.money

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class QuantityTest {
    private enum class Length(
        override val symbol: String,
    ) : MeasurementUnit {
        METRE("m"),
        KILOMETRE("km"),
    }

    private fun m(amount: String) = Quantity(BigDecimal(amount), Length.METRE)

    @Test
    fun `adds, subtracts and scales in the same unit`() {
        (m("1.5") + m("2.25")) shouldBe m("3.75")
        (m("1.5") - m("2")) shouldBe m("-0.5")
        (m("1.5") * BigDecimal("2")) shouldBe m("3.0")
        (m("1") < m("1.1")).shouldBeTrue()
        m("2.50").toString() shouldBe "2.50 m"
    }

    @Test
    fun `equality ignores the scale of the amount`() {
        m("3") shouldBe m("3.00")
        m("3").hashCode() shouldBe m("3.00").hashCode()
        setOf(m("3"), m("3.0"), m("3.00")).size shouldBe 1
        (m("3") == Quantity(BigDecimal("3"), Length.KILOMETRE)) shouldBe false
        m("3").equals("3 m") shouldBe false
    }

    @Test
    fun `refuses to mix units`() {
        val km = Quantity(BigDecimal.ONE, Length.KILOMETRE)
        shouldThrow<IllegalArgumentException> { m("1") + km }
        shouldThrow<IllegalArgumentException> { m("1") - km }
        shouldThrow<IllegalArgumentException> { m("1") < km }
    }
}
