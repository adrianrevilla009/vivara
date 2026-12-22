package io.github.adrianrevilla009.vivara.nutrition.adapters.outbound

import io.github.adrianrevilla009.vivara.nutrition.application.Recipes
import io.github.adrianrevilla009.vivara.nutrition.domain.Content
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Measure
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.nutrition.domain.Recipe
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeId
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeName
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.sql.ResultSet
import java.util.UUID

private val json = JsonMapper()

/** Who sees a recipe is decided by the policy of the table. */
@Repository
class JdbcRecipes(
    private val jdbc: JdbcClient,
) : Recipes {
    override fun newest(
        before: RecipeId?,
        limit: Int,
    ): List<Recipe> =
        jdbc
            .sql("SELECT * FROM recipe WHERE :before::uuid IS NULL OR id < :before::uuid ORDER BY id DESC LIMIT :limit")
            .param("before", before?.value)
            .param("limit", limit)
            .query { row, _ -> row.toRecipe() }
            .list()

    override fun find(id: RecipeId): Recipe? =
        jdbc
            .sql("SELECT * FROM recipe WHERE id = :id")
            .param("id", id.value)
            .query { row, _ -> row.toRecipe() }
            .optional()
            .orElse(null)

    override fun count(author: ActorId): Int =
        jdbc
            .sql("SELECT count(*) FROM recipe WHERE author_id = :author")
            .param("author", author.value)
            .query(Int::class.java)
            .single()

    override fun add(recipe: Recipe) {
        jdbc
            .sql(
                "INSERT INTO recipe (id, tenant_id, author_id, name, portions, shared, ingredients) VALUES (:id, " +
                    "current_setting('app.tenant_id')::uuid, :author, :name, :portions, :shared, :ingredients::jsonb)",
            ).param("id", recipe.id.value)
            .param("author", recipe.author.value)
            .param("name", recipe.name.value)
            .param("portions", recipe.portions.value)
            .param("shared", recipe.shared)
            .param("ingredients", json.writeValueAsString(recipe.ingredients.map { it.toColumns() }))
            .update()
    }

    override fun remove(id: RecipeId) {
        jdbc.sql("DELETE FROM recipe WHERE id = :id").param("id", id.value).update()
    }

    private fun Content.Food.toColumns() =
        mapOf(
            "foodId" to "$id",
            "name" to name,
            "brand" to brand,
            "quantity" to quantity.value.toPlainString(),
            "measure" to measure.name,
            "nutrients" to json.readTree(perBase.toJson()),
        )

    private fun ResultSet.toRecipe() =
        Recipe(
            RecipeId(getObject("id", UUID::class.java)),
            RecipeName.of(getString("name")).stored(),
            Quantity.of(getBigDecimal("portions")).stored(),
            json.readTree(getString("ingredients")).values().map { it.toFood() },
            ActorId(getObject("author_id", UUID::class.java)),
            getBoolean("shared"),
        )

    private fun JsonNode.toFood() =
        Content.Food(
            FoodId.parse(this["foodId"].asString()),
            this["name"].asString(),
            this["brand"].takeUnless { it.isNull }?.asString(),
            Quantity.of(BigDecimal(this["quantity"].asString())).stored(),
            Measure.valueOf(this["measure"].asString()),
            nutrientsOf("${this["nutrients"]}"),
        )
}
