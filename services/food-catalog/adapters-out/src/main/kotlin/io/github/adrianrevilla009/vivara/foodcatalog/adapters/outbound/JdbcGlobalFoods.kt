package io.github.adrianrevilla009.vivara.foodcatalog.adapters.outbound

import io.github.adrianrevilla009.vivara.foodcatalog.application.GlobalFoods
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Origin
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

@Repository
class JdbcGlobalFoods(
    private val jdbc: NamedParameterJdbcOperations,
) : GlobalFoods {
    override fun put(
        foods: List<Food>,
        loadedAt: Instant,
    ): Int {
        val rows =
            foods.map {
                val origin = it.origin
                require(origin is Origin.Global) { "Only global foods are loaded" }
                it.facts.toColumns() +
                    mapOf(
                        "id" to it.id.value,
                        "tenant" to TenantId.PLATFORM.value,
                        "source" to origin.source.name,
                        "sourceId" to origin.sourceId,
                        "loadedAt" to Timestamp.from(loadedAt),
                    )
            }
        return jdbc.batchUpdate(PUT, rows.toTypedArray()).sum()
    }

    private companion object {
        val PUT =
            """
            INSERT INTO global_food (id, tenant_id, source, source_id, name, other_name, brand, barcode, basis,
              nutrition, servings, loaded_at)
            VALUES (:id, :tenant, :source, :sourceId, :name, :otherName, :brand, :barcode, :basis,
              :nutrition::jsonb, :servings::jsonb, :loadedAt)
            ON CONFLICT (source, source_id) DO UPDATE SET name = excluded.name, other_name = excluded.other_name,
              brand = excluded.brand, barcode = excluded.barcode, basis = excluded.basis,
              nutrition = excluded.nutrition, servings = excluded.servings, loaded_at = excluded.loaded_at
            WHERE global_food.loaded_at < excluded.loaded_at
            """.trimIndent()
    }
}
