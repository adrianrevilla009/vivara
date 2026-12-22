package io.github.adrianrevilla009.vivara.foodcatalog.adapters.outbound

import io.github.adrianrevilla009.vivara.foodcatalog.domain.Barcode
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Basis
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodFacts
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Label
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrient
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrition
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Serving
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.sql.ResultSet

private val json = JsonMapper()

/** Amounts are JSON strings, so no reader turns them into floating point. */
private fun Nutrition.toJson(): String =
    json.writeValueAsString(amounts.entries.associate { (nutrient, amount) -> nutrient.key to amount.toPlainString() })

private fun List<Serving>.toJson(): String =
    json.writeValueAsString(map { mapOf("label" to it.label.value, "amount" to it.amount.toPlainString()) })

/** The columns both food tables share, as statement parameters. */
internal fun FoodFacts.toColumns(): Map<String, Any?> =
    mapOf(
        "name" to name.value,
        "otherName" to otherName?.value,
        "brand" to brand?.value,
        "barcode" to barcode?.value,
        "basis" to basis.name,
        "nutrition" to nutrition.toJson(),
        "servings" to servings.toJson(),
    )

/** The same columns, read back. */
internal fun ResultSet.toFacts() =
    FoodFacts(
        name = label("name").stored(),
        otherName = label("other_name"),
        brand = label("brand"),
        barcode = getString("barcode")?.let { Barcode.of(it).stored() },
        basis = Basis.valueOf(getString("basis")),
        nutrition = nutrition(),
        servings =
            json.readTree(getString("servings")).values().map {
                Serving.of(Label.of(it["label"].asString()).stored(), BigDecimal(it["amount"].asString())).stored()
            },
    )

private fun ResultSet.label(column: String) = getString(column)?.let { Label.of(it).stored() }

private fun ResultSet.nutrition(): Nutrition {
    val amounts =
        json.readTree(getString("nutrition")).properties().associate { (key, amount) ->
            Nutrient.ofKey(key).stored() to BigDecimal(amount.asString())
        }
    return Nutrition.per100(amounts).getOrNull().stored()
}

private fun <T : Any> T?.stored(): T = checkNotNull(this) { "A food is stored with a value that is not valid" }
