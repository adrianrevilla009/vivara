package io.github.adrianrevilla009.vivara.foodcatalog.application

import io.github.adrianrevilla009.vivara.foodcatalog.domain.Barcode
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodId
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.text.Normalizer
import java.util.Optional

/** The words somebody looks for: lower case, without accents, letters and digits only. */
@JvmInline
value class SearchText private constructor(
    val words: List<String>,
) {
    override fun toString(): String = words.joinToString(" ")

    companion object {
        const val MIN_LENGTH = 2
        const val MAX_LENGTH = 100
        private const val MAX_WORDS = 8
        private val ACCENTS = Regex("\\p{Mn}+")
        private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

        /** Null when too little or too much is asked for. */
        fun of(text: String): SearchText? {
            val plain = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()
            val words = plain.split(SEPARATORS).filter { it.isNotEmpty() }.take(MAX_WORDS)
            val enough = words.sumOf { it.length } >= MIN_LENGTH && text.length <= MAX_LENGTH
            return if (enough) SearchText(words) else null
        }
    }
}

class FindFoods(
    private val work: Work,
    private val foods: Foods,
) {
    fun search(
        context: RequestContext,
        text: SearchText,
        limit: Int,
    ): List<Food> = work.within(context) { foods.search(text, limit) }

    fun find(
        context: RequestContext,
        id: FoodId,
    ): Food? = work.within(context) { Optional.ofNullable(foods.find(id)) }.orElse(null)

    fun withBarcode(
        context: RequestContext,
        barcode: Barcode,
    ): Food? = work.within(context) { Optional.ofNullable(foods.withBarcode(barcode)) }.orElse(null)
}

/** The signed-in person. Only people call this service, so anything else is a programming error. */
internal val RequestContext.person: ActorId get() = (actor as Actor.User).id

internal fun <T : Any> Work.within(
    context: RequestContext,
    work: () -> T,
): T = run(context.tenantId, context.person, work)
