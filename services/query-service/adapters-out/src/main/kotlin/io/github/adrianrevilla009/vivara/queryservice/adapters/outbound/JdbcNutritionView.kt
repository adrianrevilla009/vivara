package io.github.adrianrevilla009.vivara.queryservice.adapters.outbound

import io.github.adrianrevilla009.vivara.queryservice.application.NutritionView
import io.github.adrianrevilla009.vivara.queryservice.domain.DiaryDay
import io.github.adrianrevilla009.vivara.queryservice.domain.NutrientKey
import io.github.adrianrevilla009.vivara.queryservice.domain.Nutrients
import io.github.adrianrevilla009.vivara.queryservice.domain.Period
import io.github.adrianrevilla009.vivara.queryservice.domain.Target
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.time.LocalDate

/** Tenant and person come from the transaction, which the policies of the tables compare with. */
@Repository
class JdbcNutritionView(
    private val jdbc: JdbcClient,
) : NutritionView {
    private val json = JsonMapper()

    override fun save(day: DiaryDay) {
        jdbc
            .sql(
                """
                INSERT INTO nutrition_day AS known
                  (tenant_id, person_id, date, revision, entries, totals, incomplete)
                VALUES ($OWNER, :date, :revision, :entries, :totals::jsonb, :incomplete)
                ON CONFLICT (tenant_id, person_id, date) DO UPDATE
                SET revision = excluded.revision, entries = excluded.entries, totals = excluded.totals,
                  incomplete = excluded.incomplete
                WHERE known.revision < excluded.revision
                """.trimIndent(),
            ).param("date", day.date)
            .param("revision", day.revision)
            .param("entries", day.entries)
            .param("totals", day.totals.toJson())
            .param("incomplete", day.incomplete.map { it.value }.toTypedArray())
            .update()
    }

    override fun save(target: Target) {
        jdbc
            .sql(
                """
                INSERT INTO nutrition_target AS known (tenant_id, person_id, valid_from, revision, nutrients)
                VALUES ($OWNER, :from, :revision, :nutrients::jsonb)
                ON CONFLICT (tenant_id, person_id, valid_from) DO UPDATE
                SET revision = excluded.revision, nutrients = excluded.nutrients
                WHERE known.revision < excluded.revision
                """.trimIndent(),
            ).param("from", target.from)
            .param("revision", target.revision)
            .param("nutrients", target.goal?.toJson())
            .update()
    }

    override fun daysIn(period: Period): List<DiaryDay> =
        jdbc
            .sql(
                "SELECT * FROM nutrition_day WHERE (tenant_id, person_id) = ($OWNER) " +
                    "AND date BETWEEN :from AND :to ORDER BY date",
            ).param("from", period.from)
            .param("to", period.to)
            .query { row, _ ->
                DiaryDay(
                    row.getObject("date", LocalDate::class.java),
                    row.getLong("revision"),
                    row.getInt("entries"),
                    nutrientsOf(row.getString("totals")),
                    (row.getArray("incomplete").array as Array<*>).map { NutrientKey("$it") }.toSet(),
                )
            }.list()

    override fun targetsIn(period: Period): List<Target> =
        jdbc
            .sql(
                """
                WITH mine AS (
                  SELECT * FROM nutrition_target
                  WHERE (tenant_id, person_id) = ($OWNER) AND valid_from <= :to AND nutrients IS NOT NULL
                )
                SELECT * FROM mine
                WHERE valid_from >= coalesce((SELECT max(valid_from) FROM mine WHERE valid_from <= :from), :from)
                ORDER BY valid_from
                """.trimIndent(),
            ).param("from", period.from)
            .param("to", period.to)
            .query { row, _ ->
                Target(
                    row.getObject("valid_from", LocalDate::class.java),
                    row.getLong("revision"),
                    nutrientsOf(row.getString("nutrients")),
                )
            }.list()

    /** Amounts are JSON strings, so no reader turns them into floating point. */
    private fun Nutrients.toJson(): String =
        json.writeValueAsString(amounts.entries.associate { (key, amount) -> key.value to amount.toPlainString() })

    private fun nutrientsOf(text: String) =
        Nutrients(
            json.readTree(text).properties().associate { (key, amount) ->
                NutrientKey(key) to BigDecimal(amount.asString())
            },
        )

    private companion object {
        const val OWNER = "current_setting('app.tenant_id')::uuid, current_setting('app.person_id')::uuid"
    }
}
