package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import java.text.Normalizer
import kotlin.math.abs

/** Something that is on the plate, under any of [names]. */
data class Truth(
    val names: List<String>,
    val grams: Double,
)

/** How an answer compares with what is on the plate. */
data class Score(
    /** For each candidate the foods it fits; "salad" is lettuce and arugula. */
    val fits: List<Pair<Candidate, List<Truth>>>,
    val missed: List<Truth>,
) {
    val named get() = fits.count { it.second.isNotEmpty() }
    val seen get() = fits.flatMap { it.second }.distinct()
    val gramsGuessed get() = fits.sumOf { it.first.grams.value }

    /** Every food once, and nothing else. */
    val isComplete get() = missed.isEmpty() && named == fits.size && seen.size == fits.size

    /** The foods whose weight is off by at most [share]. */
    fun weighedWithin(share: Double): List<Truth> =
        fits
            .filter { (guess, truths) ->
                val grams = truths.sumOf { it.grams }
                abs(guess.grams.value - grams) <= share * grams
            }.flatMap { it.second }
            .distinct()
}

/**
 * A name fits when it shares a word with the truth that says what the food is: "grilled chicken"
 * fits "chicken", "white rice" does not fit "egg whites".
 */
object Scores {
    private val ACCENTS = Regex("\\p{M}+")
    private val WORDS = Regex("[^a-z]+")
    private val SAYS_NOTHING =
        setOf(
            "white",
            "brown",
            "red",
            "green",
            "black",
            "yellow",
            "dark",
            "raw",
            "fresh",
            "cooked",
            "boiled",
            "grilled",
            "fried",
            "roasted",
            "baked",
            "steamed",
            "mashed",
            "sliced",
            "slice",
            "mixed",
            "with",
            "and",
            "of",
            "the",
            "on",
            "blanco",
            "integral",
            "cocido",
            "plancha",
            "horno",
            "natural",
            "con",
            "de",
            "la",
            "al",
            "el",
        )
    private val SAME = mapOf("greens" to "salad", "lettuce" to "salad", "arugula" to "salad")

    /** One way only: who sees salmon may say fish, but tuna is no salmon. */
    private val ALSO =
        mapOf(
            "berry" to listOf("strawberry", "blueberry", "raspberry", "blackberry"),
            "fish" to listOf("salmon", "cod", "tuna", "tilapia"),
            "salmon" to listOf("fish"),
            "pilaf" to listOf("rice"),
        )

    fun compare(
        candidates: List<Candidate>,
        plate: List<Truth>,
    ): Score {
        val fits =
            candidates.map { candidate ->
                val words = wordsOf(candidate.name.value)
                candidate to plate.filter { truth -> truth.names.any { accepted(it).any(words::contains) } }
            }
        return Score(fits, plate - fits.flatMap { it.second }.toSet())
    }

    /** The words that name this food, and those that are as good for it. */
    private fun accepted(name: String) = wordsOf(name).flatMap { ALSO[it].orEmpty() + it }

    private fun wordsOf(name: String): Set<String> =
        Normalizer
            .normalize(name.lowercase(), Normalizer.Form.NFD)
            .replace(ACCENTS, "")
            .split(WORDS)
            .filter { it.length > 1 && it !in SAYS_NOTHING }
            .map { SAME[it] ?: singular(it) }
            .toSet()

    private fun singular(word: String): String =
        when {
            word.endsWith("ies") -> word.dropLast(3) + "y"
            word.endsWith("ie") -> word.dropLast(2) + "y"
            word.endsWith("oes") -> word.dropLast(2)
            word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
            else -> word
        }
}
