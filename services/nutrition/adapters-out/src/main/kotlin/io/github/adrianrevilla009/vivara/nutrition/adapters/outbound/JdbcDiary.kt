package io.github.adrianrevilla009.vivara.nutrition.adapters.outbound

import io.github.adrianrevilla009.vivara.nutrition.application.Diary
import io.github.adrianrevilla009.vivara.nutrition.domain.Content
import io.github.adrianrevilla009.vivara.nutrition.domain.Entry
import io.github.adrianrevilla009.vivara.nutrition.domain.EntryId
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Meal
import io.github.adrianrevilla009.vivara.nutrition.domain.Measure
import io.github.adrianrevilla009.vivara.nutrition.domain.NutrientKey
import io.github.adrianrevilla009.vivara.nutrition.domain.Nutrients
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeId
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.LocalDate
import java.util.UUID

private val json = JsonMapper()

/** The person of the transaction, in the order of the keys. */
internal const val OWNER = "current_setting('app.tenant_id')::uuid, current_setting('app.person_id')::uuid"

internal fun <T : Any> T?.stored(): T = checkNotNull(this) { "Something is stored with a value that is not valid" }

/** Tenant and person come from the transaction, which the policies of the tables compare with. */
@Repository
class JdbcDiary(
    private val jdbc: JdbcClient,
    private val batches: NamedParameterJdbcOperations,
) : Diary {
    override fun open(date: LocalDate): Long =
        jdbc
            .sql(
                """
                INSERT INTO diary_day (tenant_id, person_id, date, revision) VALUES ($OWNER, :date, 1)
                ON CONFLICT (tenant_id, person_id, date) DO UPDATE SET revision = diary_day.revision + 1
                RETURNING revision
                """.trimIndent(),
            ).param("date", date)
            .query(Long::class.java)
            .single()

    override fun on(date: LocalDate): List<Entry> =
        jdbc
            .sql("SELECT * FROM diary_entry WHERE date = :date AND (tenant_id, person_id) = ($OWNER) ORDER BY position")
            .param("date", date)
            .query { row, _ -> row.toEntry() }
            .list()

    override fun find(id: EntryId): Entry? =
        jdbc
            .sql("SELECT * FROM diary_entry WHERE id = :id")
            .param("id", id.value)
            .query { row, _ -> row.toEntry() }
            .optional()
            .orElse(null)

    override fun add(entries: List<Entry>) {
        batches.batchUpdate(ADD, entries.map { it.toColumns() }.toTypedArray())
    }

    override fun replace(entry: Entry) {
        batches.update(REPLACE, entry.toColumns())
    }

    override fun remove(id: EntryId) {
        jdbc.sql("DELETE FROM diary_entry WHERE id = :id").param("id", id.value).update()
    }

    private fun Entry.toColumns(): Map<String, Any?> {
        val food = content as? Content.Food
        val dish = content as? Content.Dish
        val stored = food?.perBase ?: dish?.perPortion ?: content.nutrients
        return mapOf(
            "id" to id.value,
            "date" to date,
            "meal" to meal.name,
            "kind" to content.kind,
            "foodId" to food?.id?.value,
            "recipeId" to dish?.id?.value,
            "name" to (food?.name ?: dish?.name ?: (content as? Content.Quick)?.name),
            "brand" to food?.brand,
            "quantity" to (food?.quantity ?: dish?.portions)?.value,
            "measure" to food?.measure?.name,
            "nutrients" to stored.toJson(),
            "loggedAt" to Timestamp.from(loggedAt),
        )
    }

    private fun ResultSet.toEntry(): Entry {
        val nutrients = nutrientsOf(getString("nutrients"))
        val content =
            when (val kind = getString("kind")) {
                "FOOD" -> {
                    Content.Food(
                        FoodId(getObject("food_id", UUID::class.java)),
                        getString("name"),
                        getString("brand"),
                        Quantity.of(getBigDecimal("quantity")).stored(),
                        Measure.valueOf(getString("measure")),
                        nutrients,
                    )
                }

                "DISH" -> {
                    Content.Dish(
                        RecipeId(getObject("recipe_id", UUID::class.java)),
                        getString("name"),
                        Quantity.of(getBigDecimal("quantity")).stored(),
                        nutrients,
                    )
                }

                "QUICK" -> {
                    Content.Quick.of(getString("name"), nutrients.amounts).stored()
                }

                else -> {
                    error("No entry is a $kind")
                }
            }
        return Entry(
            EntryId(getObject("id", UUID::class.java)),
            getObject("date", LocalDate::class.java),
            Meal.valueOf(getString("meal")),
            content,
            getTimestamp("logged_at").toInstant(),
        )
    }

    private val Content.kind get() =
        when (this) {
            is Content.Food -> "FOOD"
            is Content.Dish -> "DISH"
            is Content.Quick -> "QUICK"
        }

    private companion object {
        const val ADD =
            "INSERT INTO diary_entry (id, tenant_id, person_id, date, meal, kind, food_id, recipe_id, name, " +
                "brand, quantity, measure, nutrients, logged_at) VALUES (:id, $OWNER, :date, :meal, :kind, " +
                ":foodId, :recipeId, :name, :brand, :quantity, :measure, :nutrients::jsonb, :loggedAt)"
        const val REPLACE =
            "UPDATE diary_entry SET meal = :meal, name = :name, quantity = :quantity, " +
                "nutrients = :nutrients::jsonb WHERE id = :id"
    }
}

/** Amounts are JSON strings, so no reader turns them into floating point. */
internal fun Nutrients.toJson(): String =
    json.writeValueAsString(amounts.entries.associate { (key, amount) -> key.value to amount.toPlainString() })

internal fun nutrientsOf(text: String) =
    Nutrients(
        json.readTree(text).properties().associate { (key, amount) ->
            NutrientKey(key) to BigDecimal(amount.asString())
        },
    )
