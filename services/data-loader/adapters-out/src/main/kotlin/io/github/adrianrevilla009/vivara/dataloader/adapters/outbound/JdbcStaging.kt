package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import io.github.adrianrevilla009.vivara.dataloader.application.Staging
import io.github.adrianrevilla009.vivara.dataloader.domain.Basis
import io.github.adrianrevilla009.vivara.dataloader.domain.LoadedFood
import io.github.adrianrevilla009.vivara.dataloader.domain.NutrientKey
import io.github.adrianrevilla009.vivara.dataloader.domain.Portion
import io.github.adrianrevilla009.vivara.dataloader.domain.Source
import io.github.adrianrevilla009.vivara.dataloader.domain.SourceRecord
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal

private val json = JsonMapper()

@Repository
class JdbcStaging(
    private val jdbc: JdbcClient,
    private val batches: JdbcOperations,
) : Staging {
    override fun put(
        source: Source,
        foods: List<LoadedFood>,
    ) {
        batches.batchUpdate(
            """
            INSERT INTO staged_food AS old (source, source_id, tenant_id, edition, content) VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (source, source_id) DO UPDATE SET edition = excluded.edition, content = excluded.content
            WHERE old.edition < excluded.edition OR (old.edition = excluded.edition AND old.content <> excluded.content)
            """.trimIndent(),
            foods.map { arrayOf<Any>(source.name, it.sourceId, TenantId.PLATFORM.value, it.edition, it.toJson()) },
        )
    }

    /**
     * PostgreSQL still remembers the table as it was before the load and would sort all
     * of a new source for every batch. Its own refresh can come many minutes later.
     */
    override fun complete() {
        jdbc.sql("ANALYZE staged_food").update()
    }

    override fun unsent(
        source: Source,
        limit: Int,
    ): List<LoadedFood> =
        jdbc
            .sql(
                """
                SELECT source_id, edition, content FROM staged_food
                WHERE source = ? AND sent IS DISTINCT FROM hash ORDER BY source_id LIMIT ?
                """.trimIndent(),
            ).params(source.name, limit)
            .query { row, _ ->
                json.readTree(row.getString("content")).toFood(row.getString("source_id"), row.getLong("edition"))
            }.list()

    override fun markSent(
        source: Source,
        foods: List<LoadedFood>,
    ) {
        jdbc
            .sql("UPDATE staged_food SET sent = hash WHERE source = :source AND source_id IN (:ids)")
            .param("source", source.name)
            .param("ids", foods.map { it.sourceId })
            .update()
    }

    private fun LoadedFood.toJson(): String =
        json.writeValueAsString(
            mapOf(
                "name" to name,
                "otherName" to otherName,
                "brand" to brand,
                "barcode" to barcode,
                "basis" to basis.name,
                "nutrition" to nutrition.entries.associate { "${it.key}" to it.value.toPlainString() }.toSortedMap(),
                "portions" to portions.map { mapOf("label" to it.label, "amount" to it.amount.toPlainString()) },
            ),
        )

    private fun JsonNode.toFood(
        sourceId: String,
        edition: Long,
    ): LoadedFood {
        val record =
            SourceRecord(
                sourceId = sourceId,
                edition = edition,
                name = this["name"].asString(),
                otherName = this["otherName"].asStringOpt().orElse(null),
                brand = this["brand"].asStringOpt().orElse(null),
                barcode = this["barcode"].asStringOpt().orElse(null),
                basis = Basis.valueOf(this["basis"].asString()),
                nutrition =
                    this["nutrition"].properties().associate { (key, amount) ->
                        NutrientKey(key) to BigDecimal(amount.asString())
                    },
                portions =
                    this["portions"].values().map {
                        Portion(
                            it["label"].asString(),
                            BigDecimal(it["amount"].asString()),
                        )
                    },
            )
        return checkNotNull(
            LoadedFood.of(record).getOrNull(),
        ) { "Food $sourceId is staged with a value that is not valid" }
    }
}
