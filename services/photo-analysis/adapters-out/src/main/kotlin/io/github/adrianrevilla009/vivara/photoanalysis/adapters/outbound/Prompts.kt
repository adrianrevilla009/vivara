package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.ModelFailure
import io.github.adrianrevilla009.vivara.photoanalysis.application.Question
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Confidence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodName
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Grams
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Language
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import tools.jackson.core.JacksonException
import tools.jackson.module.kotlin.readValue

/** The prompts of `docs/prompts` that this service uses, and the answer they ask for. */
class Prompts(
    private val used: Map<Kind, String> = mapOf(Kind.PHOTO to "food-photo/v1", Kind.SENTENCE to "food-sentence/v1"),
) {
    private val texts =
        used.mapValues { (_, name) ->
            val file = checkNotNull(javaClass.getResource("/prompts/$name.md")) { "There is no prompt $name" }
            file.readText()
        }

    val names get() = used.values

    fun nameOf(kind: Kind): String = used.getValue(kind)

    fun textFor(question: Question): String =
        texts.getValue(question.kind).replace(
            "{{language}}",
            when (question.language) {
                Language.SPANISH -> "Spanish"
                Language.ENGLISH -> "English"
            },
        )

    /** What goes into the message of the person: never part of the prompt. */
    fun wordsOf(question: Question): String =
        when (question) {
            is Question.OfPhoto -> {
                "What is there to eat in this photo?"
            }

            is Question.OfSentence -> {
                val before =
                    question.before.map {
                        mapOf("name" to it.name.value, "grams" to it.grams.value, "confidence" to it.confidence.percent)
                    }
                JSON.writeValueAsString(
                    mapOf("before" to before.ifEmpty { null }, "words" to question.sentence.value)
                        .filterValues { it != null },
                )
            }
        }

    /** Models round, repeat and overdo. What does not fit is dropped; without the agreed shape nothing is known. */
    @Suppress("SwallowedException") // its message may repeat what somebody eats
    fun candidatesIn(
        answer: String,
        cost: Micros = Micros.NOTHING,
    ): List<Candidate> {
        val foods =
            try {
                JSON.readValue<Answer>(answer).foods
            } catch (failure: JacksonException) {
                throw ModelFailure(
                    "The answer is not what was agreed: ${failure.javaClass.simpleName}",
                    wasAnswered = true,
                    cost = cost,
                )
            } ?: throw ModelFailure("The answer has no foods", wasAnswered = true, cost = cost)
        return foods
            .mapNotNull { it.toCandidate() }
            .distinctBy { it.name.value.lowercase() }
            .sortedByDescending { it.grams.value }
            .take(Reading.MOST)
    }

    private fun Food.toCandidate(): Candidate? {
        val called = name?.let(FoodName::of)
        val weight = Grams.of(grams?.toInt())
        val sure = (confidence?.toInt() ?: 0).coerceIn(0, Confidence.WHOLE)
        return if (called != null && weight != null) Candidate(called, weight, Confidence(sure)) else null
    }

    private data class Answer(
        val foods: List<Food>?,
    )

    private data class Food(
        val name: String?,
        val grams: Double?,
        val confidence: Double?,
    )

    companion object {
        private fun of(
            type: String,
            vararg more: Pair<String, Any>,
        ) = mapOf("type" to type, *more)

        /** Without limits on numbers and lengths: not every model knows them, and [candidatesIn] checks. */
        val SCHEMA: Map<String, Any> =
            of(
                "object",
                "properties" to
                    mapOf(
                        "foods" to
                            of(
                                "array",
                                "items" to
                                    of(
                                        "object",
                                        "properties" to
                                            mapOf(
                                                "name" to of("string"),
                                                "grams" to of("integer"),
                                                "confidence" to of("integer"),
                                            ),
                                        "required" to listOf("name", "grams", "confidence"),
                                        "additionalProperties" to false,
                                    ),
                            ),
                    ),
                "required" to listOf("foods"),
                "additionalProperties" to false,
            )
    }
}

internal val Question.kind get() =
    when (this) {
        is Question.OfPhoto -> Kind.PHOTO
        is Question.OfSentence -> Kind.SENTENCE
    }
