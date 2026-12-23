package io.github.adrianrevilla009.vivara.photoanalysis.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Instant
import java.util.UUID

@JvmInline
value class AnalysisId(
    val value: UUID,
) {
    override fun toString() = value.toString()

    companion object {
        fun parse(text: String) = AnalysisId(UUID.fromString(text))
    }
}

/** What a food is called, by the model or by the person. */
@JvmInline
value class FoodName private constructor(
    val value: String,
) {
    override fun toString() = value

    companion object {
        const val LONGEST = 100

        fun of(text: String): FoodName? =
            text
                .trim()
                .replace(Regex("\\s+"), " ")
                .takeIf { it.isNotEmpty() && it.length <= LONGEST && it.none(Char::isISOControl) }
                ?.let(::FoodName)
    }
}

@JvmInline
value class Grams(
    val value: Int,
) {
    init {
        require(value in RANGE) { "A helping weighs from ${RANGE.first} to ${RANGE.last} g" }
    }

    companion object {
        val RANGE = 1..5_000

        fun of(value: Int?): Grams? = value?.takeIf(RANGE::contains)?.let(::Grams)
    }
}

/** How sure the model says it is, in percent. It is no probability: see the accuracy report. */
@JvmInline
value class Confidence(
    val percent: Int,
) {
    init {
        require(percent in 0..WHOLE) { "A confidence is a percentage" }
    }

    companion object {
        const val WHOLE = 100
    }
}

/** A food the model believes to see. Only a person turns it into something eaten. */
data class Candidate(
    val name: FoodName,
    val grams: Grams,
    val confidence: Confidence,
)

enum class Kind { PHOTO, SENTENCE }

/** The language in which foods are named, so that the catalog finds them. */
enum class Language(
    val code: String,
) {
    SPANISH("es"),
    ENGLISH("en"),
    ;

    companion object {
        fun of(code: String?): Language? = entries.find { it.code == code }
    }
}

/** Money in millionths of a US dollar, as prices per token need it. */
@JvmInline
value class Micros(
    val value: Long,
) : Comparable<Micros> {
    init {
        require(value >= 0) { "Nothing costs less than nothing" }
    }

    operator fun plus(other: Micros) = Micros(value + other.value)

    override fun compareTo(other: Micros) = value.compareTo(other.value)

    companion object {
        val NOTHING = Micros(0)
    }
}

/** What an answer took. */
data class Effort(
    val millis: Long,
    val tokensIn: Int,
    val tokensOut: Int,
    val cost: Micros,
)

/** An answer of a model, and where it came from, so that answers can be compared later. */
data class Reading(
    val model: String,
    /** Of the prompt, such as `food-photo/v1`. */
    val prompt: String,
    val candidates: List<Candidate>,
    val effort: Effort,
) {
    init {
        require(candidates.size <= MOST) { "At most $MOST foods" }
    }

    companion object {
        const val MOST = 12
    }
}

enum class Failure {
    /** The model did not answer, or not in a way we understand, several times. */
    NO_ANSWER,

    /** The month's money for models that cost some is spent. */
    BUDGET,
}

sealed interface State {
    data object Waiting : State

    data class Read(
        val reading: Reading,
        val at: Instant,
    ) : State

    data class Failed(
        val why: Failure,
        val at: Instant,
    ) : State
}

/** Somebody asks what they are eating. */
data class Analysis(
    val id: AnalysisId,
    val person: ActorId,
    val kind: Kind,
    val language: Language,
    /** Null for a photo; a photo is kept with the job only, until it was read. */
    val sentence: Sentence?,
    /** The analysis that [sentence] corrects. */
    val after: AnalysisId?,
    /** The same for the same question, so that nobody pays for an answer twice. */
    val fingerprint: String,
    val askedAt: Instant,
    val state: State = State.Waiting,
    val verdict: Verdict? = null,
) {
    val candidates: List<Candidate> get() = (state as? State.Read)?.reading?.candidates.orEmpty()

    /** Null when nobody waits for an answer any more. */
    fun read(
        reading: Reading,
        at: Instant,
    ): Analysis? = takeIf { state == State.Waiting }?.copy(state = State.Read(reading, at))

    /** Null when nobody waits for an answer any more. */
    fun fail(
        why: Failure,
        at: Instant,
    ): Analysis? = takeIf { state == State.Waiting }?.copy(state = State.Failed(why, at))
}

/** What somebody ate, or what is wrong with the answer before, in their own words. */
@JvmInline
value class Sentence private constructor(
    val value: String,
) {
    override fun toString() = value

    companion object {
        const val LONGEST = 500

        fun of(text: String): Sentence? =
            text
                .trim()
                .takeIf { it.length in 2..LONGEST && it.none { c -> c.isISOControl() && c != '\n' } }
                ?.let(::Sentence)
    }
}
