package io.github.adrianrevilla009.vivara.foodcatalog.application

import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodFacts
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodId
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Origin
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Source
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import java.time.Instant

/** Part of a load: foods of one source by their id there. */
data class Batch(
    val source: Source,
    val loadedAt: Instant,
    val foods: Map<String, FoodFacts>,
)

/**
 * Puts loaded foods into the catalog. Batches may come twice or in any order: a
 * food is written only by a load newer than the one it came from, so no list of
 * handled events is needed.
 */
class ImportFoods(
    private val work: Work,
    private val foods: GlobalFoods,
) {
    fun handle(batch: Batch): Int {
        // Always in the same order, so two batches never wait for each other in a circle.
        val sorted =
            batch.foods.toSortedMap().map { (sourceId, facts) ->
                Food(FoodId(UuidV7.generate()), facts, Origin.Global(batch.source, sourceId))
            }
        return work.asPlatform { foods.put(sorted, batch.loadedAt) }
    }
}
