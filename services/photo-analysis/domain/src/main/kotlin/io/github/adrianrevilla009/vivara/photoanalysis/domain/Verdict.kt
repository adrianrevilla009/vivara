package io.github.adrianrevilla009.vivara.photoanalysis.domain

import java.time.Instant
import java.util.UUID
import kotlin.math.absoluteValue

/** Of the food catalog. */
@JvmInline
value class FoodId(
    val value: UUID,
)

/** A food as the person logged it. */
data class Eaten(
    /** The place of the candidate it was made from; null for a food the model missed. */
    val candidate: Int?,
    val name: FoodName,
    val grams: Grams,
    /** In the food catalog; null when it was logged by hand. */
    val food: FoodId?,
)

/** What the person made of the candidates: the feedback models are measured with. */
data class Verdict(
    val eaten: List<Eaten>,
    val at: Instant,
) {
    init {
        require(eaten.size <= Reading.MOST * 2) { "Too many foods" }
        require(eaten.mapNotNull { it.candidate }.let { it.size == it.distinct().size }) { "A candidate is eaten once" }
    }

    /** Null when a food says it comes from a candidate that does not exist. */
    fun comparedTo(candidates: List<Candidate>): Correction? {
        val pairs = eaten.filter { it.candidate != null }.map { candidates.getOrNull(checkNotNull(it.candidate)) to it }
        if (pairs.any { it.first == null }) return null
        val right = pairs.count { (guess, it) -> guess?.name == it.name && guess.grams == it.grams }
        return Correction(
            right = right,
            changed = pairs.size - right,
            wrong = candidates.size - pairs.size,
            missed = eaten.size - pairs.size,
            gramsOff = pairs.sumOf { (guess, it) -> ((guess?.grams?.value ?: 0) - it.grams.value).absoluteValue },
        )
    }
}

/** Numbers only: they say how good the model is and nothing about what anybody eats. */
data class Correction(
    val right: Int,
    val changed: Int,
    /** Not on the plate. */
    val wrong: Int,
    /** On the plate, but not seen. */
    val missed: Int,
    val gramsOff: Int,
)
