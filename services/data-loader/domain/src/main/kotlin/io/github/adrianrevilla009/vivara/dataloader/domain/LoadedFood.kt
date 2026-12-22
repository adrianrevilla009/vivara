package io.github.adrianrevilla009.vivara.dataloader.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import java.math.BigDecimal
import java.math.RoundingMode

/** Where foods come from. */
enum class Source { USDA, OPEN_FOOD_FACTS, BEDCA, AESAN }

/** The key of a nutrient in the food catalog; its end names the unit. */
@JvmInline
value class NutrientKey(
    val value: String,
) {
    override fun toString(): String = value

    /** The largest amount 100 g can hold. */
    internal val max: BigDecimal
        get() =
            when {
                value.endsWith("Kcal") -> MAX_KCAL
                value.endsWith("Ug") -> MAX_MICROGRAMS
                value.endsWith("Mg") -> MAX_MILLIGRAMS
                else -> MAX_GRAMS
            }.toBigDecimal()

    companion object {
        val ENERGY = NutrientKey("energyKcal")
        val PROTEIN = NutrientKey("proteinG")

        /** Without fibre, as European labels do. */
        val CARBOHYDRATE = NutrientKey("carbohydrateG")
        val SUGAR = NutrientKey("sugarG")
        val FAT = NutrientKey("fatG")
        val SATURATED_FAT = NutrientKey("saturatedFatG")
        val FIBER = NutrientKey("fiberG")
        val SALT = NutrientKey("saltG")

        /** Pure fat has 900 kcal; labels round up. */
        private const val MAX_KCAL = 950
        private const val MAX_GRAMS = 100
        private const val MAX_MILLIGRAMS = 100_000
        private const val MAX_MICROGRAMS = 1_000_000
    }
}

/** What 100 of nutrients are measured in. */
enum class Basis { G, ML }

data class Portion(
    val label: String,
    val amount: BigDecimal,
)

/** A record as its source has it, in our units and otherwise unchecked. */
data class SourceRecord(
    /** Stable from one release of the source to the next. */
    val sourceId: String,
    /** Grows with every edition of the same record; the highest one counts. */
    val edition: Long,
    val name: String?,
    val otherName: String? = null,
    val brand: String? = null,
    val barcode: String? = null,
    val basis: Basis = Basis.G,
    val nutrition: Map<NutrientKey, BigDecimal>,
    val portions: List<Portion> = emptyList(),
)

/** Why a record cannot be used. */
enum class Defect { NO_ID, NO_NAME, NO_ENERGY, IMPOSSIBLE_AMOUNT, PART_ABOVE_WHOLE, MORE_THAN_THE_WHOLE }

/** A food the catalog will accept. */
@ConsistentCopyVisibility
data class LoadedFood private constructor(
    val sourceId: String,
    val edition: Long,
    val name: String,
    val otherName: String?,
    val brand: String?,
    /** GTIN-14. */
    val barcode: String?,
    val basis: Basis,
    val nutrition: Map<NutrientKey, BigDecimal>,
    val portions: List<Portion>,
) {
    companion object {
        private const val MOST_PORTIONS = 10
        private val WHOLE = 105.toBigDecimal()
        private val ROUNDING = BigDecimal.ONE
        private val COMPONENTS =
            listOf(
                NutrientKey.PROTEIN,
                NutrientKey.CARBOHYDRATE,
                NutrientKey.FAT,
                NutrientKey.FIBER,
                NutrientKey.SALT,
            )
        private val PARTS =
            mapOf(NutrientKey.SUGAR to NutrientKey.CARBOHYDRATE, NutrientKey.SATURATED_FAT to NutrientKey.FAT)

        /**
         * Name and nutrients have to be right. A brand, barcode or portion that is
         * not is left out: the food is still worth having.
         */
        fun of(record: SourceRecord): Outcome<Defect, LoadedFood> {
            val name = record.name?.let(::cleanText)
            val defect =
                when {
                    !SOURCE_ID.matches(record.sourceId) -> Defect.NO_ID
                    name == null -> Defect.NO_NAME
                    else -> defectOf(record.nutrition)
                }
            return if (name == null || defect != null) {
                Outcome.failure(defect ?: Defect.NO_NAME)
            } else {
                Outcome.success(
                    LoadedFood(
                        sourceId = record.sourceId,
                        edition = record.edition,
                        name = name,
                        otherName = record.otherName?.let(::cleanText),
                        brand = record.brand?.let(::cleanText),
                        barcode = record.barcode?.let(::gtin14),
                        basis = record.basis,
                        nutrition = record.nutrition.mapValues { rounded(it.value) },
                        portions =
                            record.portions
                                .mapNotNull(::cleanPortion)
                                .distinct()
                                .take(MOST_PORTIONS),
                    ),
                )
            }
        }

        private fun defectOf(nutrition: Map<NutrientKey, BigDecimal>): Defect? =
            when {
                NutrientKey.ENERGY !in nutrition -> Defect.NO_ENERGY

                nutrition.any { (key, amount) ->
                    !amount.isReadable || amount.signum() < 0 || amount > key.max
                } -> Defect.IMPOSSIBLE_AMOUNT

                PARTS.any { (part, whole) -> nutrition.exceeds(part, whole) } -> Defect.PART_ABOVE_WHOLE

                COMPONENTS.sumOf { nutrition[it] ?: BigDecimal.ZERO } > WHOLE -> Defect.MORE_THAN_THE_WHOLE

                else -> null
            }

        private fun Map<NutrientKey, BigDecimal>.exceeds(
            part: NutrientKey,
            whole: NutrientKey,
        ): Boolean {
            val most = this[whole]?.plus(ROUNDING)
            return most != null && (this[part] ?: BigDecimal.ZERO) > most
        }
    }
}

private const val MOST_CHARACTERS = 200
private const val DECIMALS = 3
private const val MOST_DIGITS = 30
private const val GTIN_LENGTH = 14
private const val ODD_WEIGHT = 3
private const val BASE = 10
private val SOURCE_ID = Regex("^[!-~]{1,40}$")
private val SPACES = Regex("\\s+")
private val CODE = Regex("^[0-9]{8,14}$")
private val MOST_PER_PORTION = 5_000.toBigDecimal()

/** One line of readable text; what is too long is cut. Null when nothing is left. */
private fun cleanText(text: String): String? {
    val line = text.filterNot { it.isISOControl() && !it.isWhitespace() }.replace(SPACES, " ").trim()
    val fits = line.codePointCount(0, line.length) <= MOST_CHARACTERS
    val end = if (fits) line.length else line.offsetByCodePoints(0, MOST_CHARACTERS)
    return line.substring(0, end).trim().ifEmpty { null }
}

/** Whether it is safe to calculate with: `1e-999999999` is a short text, but fills the memory when written out. */
private val BigDecimal.isReadable get() = scale() in -MOST_DIGITS..MOST_DIGITS

private fun rounded(amount: BigDecimal): BigDecimal {
    val plain = amount.setScale(DECIMALS, RoundingMode.HALF_UP).stripTrailingZeros()
    return if (plain.scale() < 0) plain.setScale(0) else plain
}

private fun cleanPortion(portion: Portion): Portion? {
    val label = cleanText(portion.label)
    val amount = portion.amount.takeIf { it.isReadable && it <= MOST_PER_PORTION }?.let(::rounded)
    return if (label == null || amount == null || amount.signum() <= 0) null else Portion(label, amount)
}

/** With 14 digits, or null when the check digit is wrong: sources hold many made-up codes. */
fun gtin14(text: String): String? =
    text
        .trim()
        .takeIf(CODE::matches)
        ?.padStart(GTIN_LENGTH, '0')
        ?.takeIf { code -> checkSum(code) % BASE == 0 && code.any { it != '0' } }

private fun checkSum(code: String) =
    code.mapIndexed { index, digit -> digit.digitToInt() * (if (index % 2 == 0) ODD_WEIGHT else 1) }.sum()
