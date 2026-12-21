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
    fun `refuses to mix units`() {
        val km = Quantity(BigDecimal.ONE, Length.KILOMETRE)
        shouldThrow<IllegalArgumentException> { m("1") + km }
        shouldThrow<IllegalArgumentException> { m("1") - km }
        shouldThrow<IllegalArgumentException> { m("1") < km }
    }
}
