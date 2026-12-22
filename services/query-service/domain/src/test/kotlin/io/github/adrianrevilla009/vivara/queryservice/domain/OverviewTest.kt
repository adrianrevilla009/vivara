package io.github.adrianrevilla009.vivara.queryservice.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.math.BigDecimal
import java.time.LocalDate

class OverviewTest {
    private val monday = LocalDate.of(2026, 11, 30)

    private fun nutrients(vararg amounts: Pair<String, String>) =
        Nutrients(amounts.associate { (key, amount) -> NutrientKey(key) to BigDecimal(amount) })

    private fun day(
        plus: Long,
        totals: Nutrients,
        entries: Int = 1,
        incomplete: Set<NutrientKey> = emptySet(),
    ) = DiaryDay(monday.plusDays(plus), 1, entries, totals, incomplete)

    @Test
    fun `averages count the days that know a nutrient`() {
        val overview =
            Overview(
                listOf(
                    day(0, nutrients("energyKcal" to "2000", "ironMg" to "7")),
                    day(1, nutrients("energyKcal" to "1500")),
                    day(2, nutrients("energyKcal" to "1500.001")),
                    day(3, nutrients(), entries = 0),
                ),
                emptyList(),
            )

        overview.average shouldBe nutrients("energyKcal" to "1666.667", "ironMg" to "7.000")
        overview.days.map { it.day.date } shouldContainExactly List(3) { monday.plusDays(it.toLong()) }
        overview.incomplete shouldBe setOf(NutrientKey("ironMg"))
        Overview(emptyList(), emptyList()).average shouldBe nutrients()
    }

    @Test
    fun `an average of incomplete days is incomplete`() {
        val totals = nutrients("energyKcal" to "2000", "ironMg" to "7")

        Overview(listOf(day(0, totals), day(1, totals, incomplete = setOf(NutrientKey("ironMg")))), emptyList())
            .incomplete shouldBe setOf(NutrientKey("ironMg"))
        Overview(listOf(day(0, totals)), emptyList()).incomplete shouldBe emptySet()
    }

    @Test
    fun `each day has the target that held on it`() {
        fun target(
            plus: Long,
            energy: String?,
        ) = Target(monday.plusDays(plus), 1, energy?.let { nutrients("energyKcal" to it) })
        val days = listOf(3L, 0, 1, 2).map { day(it, nutrients("energyKcal" to "1")) }

        val overview = Overview(days, listOf(target(3, null), target(2, "1800"), target(1, "2000")))

        overview.days.map {
            it.goal
                ?.amounts
                ?.values
                ?.single()
                ?.toInt()
        } shouldContainExactly
            listOf(null, 2000, 1800, 1800)
    }

    @Test
    fun `a period is one day to one leap year`() {
        Period(monday, monday)
        Period(monday, monday.plusDays(365))
        shouldThrow<IllegalArgumentException> { Period(monday, monday.minusDays(1)) }
        shouldThrow<IllegalArgumentException> { Period(monday, monday.plusDays(366)) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["-1", "1e999999999", "1e-999999999", "123456789012345678901"])
    fun `amounts are bounded`(amount: String) {
        shouldThrow<IllegalArgumentException> { nutrients("energyKcal" to amount) }
        shouldThrow<IllegalArgumentException> { NutrientKey("a b") }
    }
}
