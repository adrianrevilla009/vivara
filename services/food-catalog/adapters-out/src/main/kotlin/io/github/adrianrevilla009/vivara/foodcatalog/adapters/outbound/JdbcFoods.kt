package io.github.adrianrevilla009.vivara.foodcatalog.adapters.outbound

import io.github.adrianrevilla009.vivara.foodcatalog.application.Foods
import io.github.adrianrevilla009.vivara.foodcatalog.application.OwnFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.SearchText
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Barcode
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodId
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Origin
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Source
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.util.UUID

/** The two tables have the same columns for facts; only the origin differs. */
private enum class FoodTable(
    val table: String,
    /** Foods that agree in this are shown once; sources list a product again for every package. */
    val sameness: String,
    /** Which of several foods with one barcode counts. */
    val preference: String,
    val origin: (ResultSet) -> Origin,
) {
    OWN("own_food", "id, name_key, brand", "shared, id DESC", {
        Origin.Own(
            TenantId(it.getObject("tenant_id", UUID::class.java)),
            ActorId(it.getObject("author_id", UUID::class.java)),
            it.getBoolean("shared"),
        )
    }),
    GLOBAL("global_food", "name_key, brand", "id DESC", {
        Origin.Global(Source.valueOf(it.getString("source")), it.getString("source_id"))
    }),
    ;

    fun read(row: ResultSet) = Food(FoodId(row.getObject("id", UUID::class.java)), row.toFacts(), origin(row))
}

private class Hit(
    val food: Food,
    val closeness: Double,
    val nameKey: String,
)

private val CLOSEST_FIRST =
    compareByDescending<Hit> { it.closeness }
        .thenBy { it.food.facts.brand != null }
        .thenBy { it.nameKey.length }
        .thenBy { it.nameKey }

private const val EXACT = "SELECT id, name_key, brand FROM %s WHERE name_key = :text LIMIT 500"
private const val BEGINNING =
    "SELECT id, name_key, brand FROM %s WHERE name_key ~>=~ :text AND name_key ~<~ :beyond LIMIT 2000"
private const val ANYWHERE = "SELECT id, name_key, brand FROM %s WHERE words @@ food_query(:words) LIMIT 2000"

/** Row-level security limits own foods to what the person may see. */
@Repository
class JdbcFoods(
    private val jdbc: JdbcClient,
) : Foods {
    override fun search(
        text: SearchText,
        limit: Int,
    ): List<Food> {
        // The planner cannot know how common a word is. When it guesses "very", it reads the table
        // from the start until the limit is reached, which for a rare word is the whole table.
        jdbc.sql("SET LOCAL enable_seqscan = off").update()
        return best(limit) { it.byWords(text, limit) }.ifEmpty { best(limit) { it.byLikeness(text, limit) } }
    }

    /** Both tables compete in one order; an own food wins a draw, because the sort is stable. */
    private fun best(
        limit: Int,
        find: (FoodTable) -> List<Hit>,
    ): List<Food> =
        FoodTable.entries
            .flatMap(find)
            .sortedWith(CLOSEST_FIRST)
            .take(limit)
            .map { it.food }

    /**
     * Exact names first, then names that begin like the text, then foods without a
     * brand, then short names. The same name of the same brand is shown once. A
     * very common word matches tens of thousands of foods; the inner limits keep
     * the time for it bounded.
     *
     * Names that begin like the text come before all others, so when they are
     * enough nobody looks further. That is the case for the common words, whose
     * foods lie all over the table and take the longest to read.
     */
    private fun FoodTable.byWords(
        text: SearchText,
        limit: Int,
    ): List<Hit> {
        val beginning = among(listOf(EXACT, BEGINNING), text, limit)
        return if (beginning.size == limit) beginning else among(listOf(EXACT, BEGINNING, ANYWHERE), text, limit)
    }

    private fun FoodTable.among(
        candidates: List<String>,
        text: SearchText,
        limit: Int,
    ): List<Hit> =
        jdbc
            .sql(
                """
                WITH hit AS (${candidates.joinToString(" UNION ") { "(${it.format(table)})" }}), best AS (
                  SELECT (array_agg(id ORDER BY id))[1] AS id, name_key, brand FROM hit GROUP BY $sameness
                  ORDER BY name_key = :text DESC, starts_with(name_key, :text) DESC, brand IS NOT NULL,
                    length(name_key), name_key, brand LIMIT :limit
                )
                SELECT f.*, CASE WHEN f.name_key = :text THEN 2 WHEN starts_with(f.name_key, :text) THEN 1 ELSE 0 END
                  AS closeness FROM best JOIN $table f USING (id)
                """.trimIndent(),
            ).param("text", "$text")
            .param("beyond", "$text$LAST_CHARACTER")
            .param("words", text.words.toTypedArray())
            .param("limit", limit)
            .query { row, _ -> Hit(read(row), row.getDouble("closeness"), row.getString("name_key")) }
            .list()

    /** For typing errors: names with a part that shares most groups of three letters with the text. */
    private fun FoodTable.byLikeness(
        text: SearchText,
        limit: Int,
    ): List<Hit> =
        jdbc
            .sql(
                """
                SELECT *, word_similarity(:text, names_key) AS closeness
                FROM (SELECT * FROM $table WHERE :text <% names_key LIMIT 1000) alike
                ORDER BY closeness DESC, brand IS NOT NULL, length(name_key), id LIMIT :limit
                """.trimIndent(),
            ).param("text", "$text")
            .param("limit", limit)
            .query { row, _ -> Hit(read(row), row.getDouble("closeness"), row.getString("name_key")) }
            .list()

    override fun find(id: FoodId): Food? = first("id = ?", id.value)

    override fun withBarcode(barcode: Barcode): Food? = first("barcode = ?", barcode.value)

    private fun first(
        condition: String,
        value: Any,
    ): Food? =
        FoodTable.entries.firstNotNullOfOrNull { table ->
            jdbc
                .sql("SELECT * FROM ${table.table} WHERE $condition ORDER BY ${table.preference} LIMIT 1")
                .param(value)
                .query { row, _ -> table.read(row) }
                .optional()
                .orElse(null)
        }

    private companion object {
        /** The highest code point: every text that begins with x sorts before x plus this. */
        val LAST_CHARACTER = String(Character.toChars(Character.MAX_CODE_POINT))
    }
}

@Repository
class JdbcOwnFoods(
    private val jdbc: JdbcClient,
) : OwnFoods {
    override fun add(food: Food) {
        val origin = food.origin
        require(origin is Origin.Own) { "Only people's own foods are added here" }
        val facts = food.facts
        jdbc
            .sql(
                """
                INSERT INTO own_food (id, tenant_id, author_id, shared, name, other_name, brand, barcode, basis,
                  nutrition, servings)
                VALUES (:id, :tenant, :author, :shared, :name, :otherName, :brand, :barcode, :basis,
                  :nutrition::jsonb, :servings::jsonb)
                """.trimIndent(),
            ).params(
                mapOf(
                    "id" to food.id.value,
                    "tenant" to origin.tenant.value,
                    "author" to origin.author.value,
                    "shared" to origin.shared,
                ) + facts.toColumns(),
            ).update()
    }

    override fun remove(id: FoodId) {
        jdbc.sql("DELETE FROM own_food WHERE id = ?").param(id.value).update()
    }

    override fun count(author: ActorId): Int =
        jdbc
            .sql("SELECT count(*) FROM own_food WHERE author_id = ?")
            .param(author.value)
            .query(Int::class.java)
            .single()
}
