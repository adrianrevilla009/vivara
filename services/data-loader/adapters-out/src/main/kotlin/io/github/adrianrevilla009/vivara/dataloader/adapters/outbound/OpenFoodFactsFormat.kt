package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import io.github.adrianrevilla009.vivara.dataloader.domain.NutrientKey
import io.github.adrianrevilla009.vivara.dataloader.domain.Portion
import io.github.adrianrevilla009.vivara.dataloader.domain.SourceRecord
import io.github.adrianrevilla009.vivara.dataloader.domain.gtin14
import java.io.InputStream
import java.math.BigDecimal
import java.util.zip.GZIPInputStream

/**
 * The CSV export of Open Food Facts: columns separated by tabs, without quotes,
 * all amounts per 100 g in grams. Only products sold in one of [countries]
 * (`en:spain`) that have an energy value are taken; most others are empty.
 * https://world.openfoodfacts.org/data
 */
internal class OpenFoodFactsFormat(
    private val countries: Set<String>,
) : Format {
    override fun read(
        file: InputStream,
        consume: (SourceRecord) -> Unit,
    ) {
        val rationed = Rationed(GZIPInputStream(file, BUFFER))
        rationed.bufferedReader().useLines { lines ->
            val rows = lines.iterator()
            check(rows.hasNext()) { "The file is empty" }
            val columns =
                rows
                    .next()
                    .split(TAB)
                    .withIndex()
                    .associate { (index, name) -> name to index }
            REQUIRED.forEach { check(it in columns) { "The column '$it' is missing" } }
            rows.forEach { line ->
                rationed.next()
                // Most lines are dropped here, before they are taken apart.
                if (countries.any { it in line }) Row(columns, line.split(TAB)).toRecord()?.let(consume)
            }
        }
    }

    private class Row(
        private val columns: Map<String, Int>,
        private val cells: List<String>,
    ) {
        fun text(column: String): String? = columns[column]?.let(cells::getOrNull)?.ifBlank { null }

        fun number(column: String): BigDecimal? = text(column)?.let(::numberIn)
    }

    private fun Row.toRecord(): SourceRecord? {
        val sold = text("countries_tags").orEmpty().split(',')
        val code = text("code")
        val barcode = code?.let(::gtin14)
        return if (code == null || sold.none(countries::contains) || text(ENERGY) == null) {
            null
        } else {
            SourceRecord(
                // One product is listed under its 12, 13 and 14 digits.
                sourceId = barcode ?: code,
                edition = text("last_modified_t")?.toLongOrNull() ?: 0,
                name = text("product_name"),
                otherName = text("generic_name")?.takeIf { it != text("product_name") },
                brand = text("brands")?.substringBefore(','),
                barcode = barcode,
                nutrition = NUTRIENTS.mapNotNull { (key, column) -> amount(key, column)?.let { key to it } }.toMap(),
                portions =
                    listOfNotNull(number("serving_quantity")?.let { Portion(text("serving_size") ?: "serving", it) }),
            )
        }
    }

    private fun Row.amount(
        key: NutrientKey,
        column: String,
    ): BigDecimal? {
        val grams = number(column)
        return when {
            grams == null -> null
            key.value.endsWith("Ug") -> grams.movePointRight(MICRO)
            key.value.endsWith("Mg") -> grams.movePointRight(MILLI)
            else -> grams
        }
    }

    private companion object {
        const val TAB = '\t'
        const val BUFFER = 65_536
        const val MILLI = 3
        const val MICRO = 6
        const val ENERGY = "energy-kcal_100g"
        val REQUIRED = listOf("code", "product_name", "brands", "countries_tags", "last_modified_t", ENERGY)
        val NUTRIENTS =
            mapOf(
                NutrientKey.ENERGY to ENERGY,
                NutrientKey.PROTEIN to "proteins_100g",
                NutrientKey.CARBOHYDRATE to "carbohydrates_100g",
                NutrientKey.SUGAR to "sugars_100g",
                NutrientKey.FAT to "fat_100g",
                NutrientKey.SATURATED_FAT to "saturated-fat_100g",
                NutrientKey.FIBER to "fiber_100g",
                NutrientKey.SALT to "salt_100g",
                NutrientKey("calciumMg") to "calcium_100g",
                NutrientKey("ironMg") to "iron_100g",
                NutrientKey("magnesiumMg") to "magnesium_100g",
                NutrientKey("phosphorusMg") to "phosphorus_100g",
                NutrientKey("potassiumMg") to "potassium_100g",
                NutrientKey("zincMg") to "zinc_100g",
                NutrientKey("vitaminCMg") to "vitamin-c_100g",
                NutrientKey("vitaminEMg") to "vitamin-e_100g",
                NutrientKey("vitaminB6Mg") to "vitamin-b6_100g",
                NutrientKey("iodineUg") to "iodine_100g",
                NutrientKey("seleniumUg") to "selenium_100g",
                NutrientKey("vitaminAUg") to "vitamin-a_100g",
                NutrientKey("vitaminB12Ug") to "vitamin-b12_100g",
                NutrientKey("vitaminDUg") to "vitamin-d_100g",
                NutrientKey("folateUg") to "vitamin-b9_100g",
            )
    }
}
