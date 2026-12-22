package io.github.adrianrevilla009.vivara.queryservice.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.queryservice.application.ReadNutrition
import io.github.adrianrevilla009.vivara.queryservice.domain.ComparedDay
import io.github.adrianrevilla009.vivara.queryservice.domain.Nutrients
import io.github.adrianrevilla009.vivara.queryservice.domain.Overview
import io.github.adrianrevilla009.vivara.queryservice.domain.Period
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.time.LocalDate

data class DayResponse(
    val date: LocalDate,
    val entries: Int,
    val totals: Map<String, BigDecimal>,
    val incomplete: List<String>,
    val goal: Map<String, BigDecimal>?,
)

data class OverviewResponse(
    val days: List<DayResponse>,
    val average: Map<String, BigDecimal>,
    val incomplete: List<String>,
)

/** Implements `contracts/openapi/query-service/v1.yaml`. */
@RestController
class NutritionController(
    private val nutrition: ReadNutrition,
) {
    @GetMapping("/v1/nutrition/days")
    fun days(
        context: RequestContext,
        @RequestParam from: String,
        @RequestParam to: String,
    ): OverviewResponse {
        val period =
            parsed("'from' and 'to' must be dates, at most ${Period.MOST_DAYS} days.") { Period(date(from), date(to)) }
        return nutrition.overview(context, period).toResponse()
    }

    private fun date(text: String) =
        LocalDate.parse(text).also { require(it.year in YEARS) { "No diary has such a year" } }

    private fun <T : Any> parsed(
        rule: String,
        parse: () -> T,
    ): T = runCatching(parse).getOrElse { throw PlatformException(PlatformErrors.INVALID_REQUEST, rule, cause = it) }

    private companion object {
        val YEARS = 2000..2199
    }
}

private fun Overview.toResponse() =
    OverviewResponse(days.map { it.toDay() }, average.toMessage(), incomplete.map { it.value })

private fun ComparedDay.toDay() =
    DayResponse(day.date, day.entries, day.totals.toMessage(), day.incomplete.map { it.value }, goal?.toMessage())

private fun Nutrients.toMessage() = amounts.entries.associate { (key, amount) -> key.value to amount }
