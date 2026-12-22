package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import io.github.adrianrevilla009.vivara.dataloader.domain.Basis
import io.github.adrianrevilla009.vivara.dataloader.domain.NutrientKey
import io.github.adrianrevilla009.vivara.dataloader.domain.Portion
import io.github.adrianrevilla009.vivara.dataloader.domain.SourceRecord
import io.github.adrianrevilla009.vivara.dataloader.domain.gtin14
import tools.jackson.core.JsonToken
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.InputStream
import java.math.BigDecimal
import java.util.zip.ZipInputStream

/** Reads one format, record by record. */
internal fun interface Format {
    fun read(
        file: InputStream,
        consume: (SourceRecord) -> Unit,
    )
}

/**
 * The JSON downloads of USDA FoodData Central: a zip with one document, which
 * holds one long list of foods. Nutrients are per 100 g or 100 ml already.
 * https://fdc.nal.usda.gov/download-datasets
 */
internal object UsdaFormat : Format {
    private val json = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build()

    /** Ids of FoodData Central. Where several mean the same, the first that is there counts. */
    @Suppress("MagicNumber") // a table of ids that others defined
    private val NUTRIENTS =
        mapOf(
            NutrientKey.ENERGY to listOf(1008, 2048, 2047),
            NutrientKey.PROTEIN to listOf(1003),
            NutrientKey.FAT to listOf(1004, 1085),
            NutrientKey.SATURATED_FAT to listOf(1258),
            NutrientKey.SUGAR to listOf(2000, 1063),
            NutrientKey.FIBER to listOf(1079, 2033),
            NutrientKey("calciumMg") to listOf(1087),
            NutrientKey("ironMg") to listOf(1089),
            NutrientKey("magnesiumMg") to listOf(1090),
            NutrientKey("phosphorusMg") to listOf(1091),
            NutrientKey("potassiumMg") to listOf(1092),
            NutrientKey("zincMg") to listOf(1095),
            NutrientKey("vitaminCMg") to listOf(1162),
            NutrientKey("vitaminEMg") to listOf(1109),
            NutrientKey("thiaminMg") to listOf(1165),
            NutrientKey("riboflavinMg") to listOf(1166),
            NutrientKey("niacinMg") to listOf(1167),
            NutrientKey("vitaminB6Mg") to listOf(1175),
            NutrientKey("iodineUg") to listOf(1100),
            NutrientKey("seleniumUg") to listOf(1103),
            NutrientKey("vitaminAUg") to listOf(1106),
            NutrientKey("vitaminB12Ug") to listOf(1178),
            NutrientKey("vitaminDUg") to listOf(1114),
            NutrientKey("folateUg") to listOf(1177),
        )
    private const val CARBOHYDRATE_WITH_FIBER = 1005
    private const val SODIUM_MG = 1093

    /** Salt is two and a half times its sodium; sodium comes in milligrams. */
    private val SALT_PER_SODIUM = BigDecimal("0.0025")

    override fun read(
        file: InputStream,
        consume: (SourceRecord) -> Unit,
    ) {
        val zip = ZipInputStream(file)
        checkNotNull(
            generateSequence { zip.nextEntry }.firstOrNull { it.name.endsWith(".json") },
        ) { "No JSON in the zip" }
        val rationed = Rationed(zip)
        json.createParser(rationed).use { parser ->
            while (parser.nextToken() != JsonToken.START_ARRAY) {
                checkNotNull(parser.currentToken()) { "No list of foods in the document" }
            }
            while (parser.nextToken() == JsonToken.START_OBJECT) {
                consume(parser.readValueAsTree<JsonNode>().toRecord())
                rationed.next()
            }
            check(parser.currentToken() == JsonToken.END_ARRAY) { "The list of foods holds something else" }
        }
    }

    private fun JsonNode.toRecord(): SourceRecord {
        val fdcId = number("fdcId")?.toLong() ?: 0
        val barcode = text("gtinUpc")?.let(::gtin14)
        val ndb = text("ndbNumber")
        return SourceRecord(
            // An fdcId changes with every edition of a food; the other two do not.
            sourceId =
                when {
                    barcode != null -> "gtin:$barcode"
                    ndb != null -> "ndb:$ndb"
                    fdcId > 0 -> "fdc:$fdcId"
                    else -> ""
                },
            edition = fdcId,
            name = text("description")?.let(::calm),
            brand = (text("brandName") ?: text("brandOwner"))?.let(::calm),
            barcode = barcode,
            basis = if (text("servingSizeUnit")?.lowercase() in MILLILITRES) Basis.ML else Basis.G,
            nutrition = nutrition(),
            portions = labelServing() + measuredPortions(),
        )
    }

    private fun JsonNode.nutrition(): Map<NutrientKey, BigDecimal> {
        val amounts =
            list("foodNutrients")
                .mapNotNull { entry ->
                    val id = entry["nutrient"]?.number("id")?.toInt()
                    entry.number("amount")?.let { id to it }
                }.toMap()
        val result =
            NUTRIENTS
                .mapNotNull { (key, ids) -> ids.firstNotNullOfOrNull(amounts::get)?.let { key to it } }
                .toMap(mutableMapOf())
        amounts[CARBOHYDRATE_WITH_FIBER]?.let {
            result[NutrientKey.CARBOHYDRATE] =
                (it - (result[NutrientKey.FIBER] ?: BigDecimal.ZERO)).max(BigDecimal.ZERO)
        }
        amounts[SODIUM_MG]?.let { result[NutrientKey.SALT] = it * SALT_PER_SODIUM }
        return result
    }

    /** What the label calls a serving, for example "1 cup" of 240 ml. */
    private fun JsonNode.labelServing(): List<Portion> =
        listOfNotNull(
            number("servingSize")?.let { Portion(text("householdServingFullText")?.lowercase() ?: "serving", it) },
        )

    /** For example "1 cup, chopped". */
    private fun JsonNode.measuredPortions(): List<Portion> =
        list("foodPortions").mapNotNull { portion ->
            val unit = portion["measureUnit"]?.text("name")?.takeIf { it != "undetermined" }
            val what =
                listOfNotNull(
                    unit,
                    portion.text("modifier") ?: portion.text("portionDescription"),
                ).joinToString(", ")
            val count = (portion.number("amount") ?: portion.number("value"))?.stripTrailingZeros()?.toPlainString()
            val grams = portion.number("gramWeight")
            if (what.isEmpty() || grams == null) null else Portion(listOfNotNull(count, what).joinToString(" "), grams)
        }

    private fun JsonNode.list(field: String): List<JsonNode> = this[field]?.values()?.toList().orEmpty()

    private fun JsonNode.text(field: String): String? =
        this[field]?.takeIf { it.isValueNode && !it.isNull }?.asString()?.ifBlank { null }

    private fun JsonNode.number(field: String): BigDecimal? =
        this[field]?.takeIf { it.isNumber }?.decimalValue()?.tamed()

    /** Manufacturers write in capitals only; people prefer to read "Tomato soup". */
    private fun calm(text: String): String =
        if (text.any(Char::isLowerCase)) text else text.lowercase().replaceFirstChar(Char::uppercaseChar)

    private val MILLILITRES = setOf("ml", "mlt")
}
