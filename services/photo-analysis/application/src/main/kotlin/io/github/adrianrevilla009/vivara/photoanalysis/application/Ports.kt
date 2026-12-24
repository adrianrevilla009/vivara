package io.github.adrianrevilla009.vivara.photoanalysis.application

import io.github.adrianrevilla009.vivara.photoanalysis.domain.Analysis
import io.github.adrianrevilla009.vivara.photoanalysis.domain.AnalysisId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Correction
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Language
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Plan
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Sentence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Usage
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Verdict
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** Runs work in one transaction. Never ask a model inside. */
interface Work {
    /** Sees what [person] keeps in [tenant]. */
    fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T

    /** Sees what belongs to a tenant as a whole. */
    fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T

    /** Sees what belongs to [person] whatever the tenant. */
    fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T
}

/** Runs a command once per key, unless it refuses; call it inside [Work]. */
fun interface CommandLog {
    fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String>
}

/** A photo as models get it: small, upright pixels and nothing else, above all not where it was taken. */
class Photo(
    val jpeg: ByteArray,
)

fun interface Photos {
    /** Null when it is no photo we can read. One of a [person] at a time. */
    fun prepare(
        person: ActorId,
        file: ByteArray,
    ): Photo?
}

/** What a model is asked. */
sealed interface Question {
    val language: Language

    data class OfPhoto(
        val photo: Photo,
        override val language: Language,
    ) : Question

    data class OfSentence(
        val sentence: Sentence,
        /** What was said before; [sentence] corrects it. */
        val before: List<Candidate>,
        override val language: Language,
    ) : Question
}

class ModelFailure(
    message: String,
    cause: Throwable? = null,
    /** Whether the same question may be answered later. */
    val isTemporary: Boolean = true,
    /** The model did answer, only not in a way we can use. Then the question counts. */
    val wasAnswered: Boolean = false,
    /** What the attempt cost all the same; the highest price when nobody knows. */
    val cost: Micros = Micros.NOTHING,
) : RuntimeException(message, cause)

interface FoodModel {
    val name: String

    /** The most that one answer can cost. Nothing for a model of our own. */
    val price: Micros

    /** The prompt in use, such as `food-photo/v1`. */
    fun promptOf(kind: Kind): String

    /** Takes seconds or minutes. Throws [ModelFailure]. */
    fun read(question: Question): Reading
}

/** The analyses of the person in the transaction. */
interface Analyses {
    fun find(id: AnalysisId): Analysis?

    /** The newest one with an answer to the same question. */
    fun answered(fingerprint: String): Analysis?

    fun add(analysis: Analysis)

    /** Keeps the new state. */
    fun save(analysis: Analysis)

    /** Returns false when there is a verdict already. */
    fun judge(
        id: AnalysisId,
        verdict: Verdict,
    ): Boolean

    fun remove(id: AnalysisId)

    /** What the person in [Work.asPerson] asked up to [until], or ever, in every tenant. */
    fun removeAll(until: Instant? = null)
}

/** Whose question waits. */
data class Waiting(
    val tenant: TenantId,
    val person: ActorId,
    val id: AnalysisId,
)

/** The questions that wait for a model, with their photos. */
interface Jobs {
    /** Opens its own transaction, across tenants, and sees no content. */
    fun due(
        now: Instant,
        limit: Int,
    ): List<Waiting>

    fun add(
        id: AnalysisId,
        photo: Photo?,
        at: Instant,
    )

    /** Makes the job of whoever asks first, until [until]. Returns the number of this attempt, or null. */
    fun claim(
        id: AnalysisId,
        now: Instant,
        until: Instant,
    ): Int?

    fun photoOf(id: AnalysisId): Photo?

    fun postpone(
        id: AnalysisId,
        until: Instant,
    )

    /** The photo goes with it. */
    fun remove(id: AnalysisId)

    /** Removes analyses older than 90 days in every tenant and says how many. Opens its own transaction. */
    fun forgetOld(): Int
}

/** Counts what tenants and people use. */
interface UsageBook {
    /** Holds the tenant's count until the transaction ends, so that two at once cannot both take the last one. */
    fun open(
        person: ActorId,
        day: LocalDate,
    ): Usage

    /** Like [open], for reading only: it holds nothing back. */
    fun look(
        person: ActorId,
        day: LocalDate,
    ): Usage

    fun count(
        person: ActorId,
        day: LocalDate,
        by: Int,
    )

    fun spend(
        month: YearMonth,
        cost: Micros,
    )

    /** Of all tenants together. Opens its own transaction. */
    fun spentIn(month: YearMonth): Micros
}

interface Plans {
    fun current(): Plan?

    /** Changes nothing when something newer is known. */
    fun record(
        plan: Plan,
        at: Instant,
    )
}

/** Whether people agreed that we keep data about their health. */
interface Consents {
    /** Until the transaction ends the answer does not change, so nothing can be kept beside a withdrawal. */
    fun agreedTo(): Int?

    /** Takes null for a no. Returns false when something newer is known. */
    fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    ): Boolean
}

/** Numbers about answers and what became of them. What people eat stays here. */
interface AnalysisEvents {
    fun analyzed(
        tenant: TenantId,
        id: AnalysisId,
        kind: Kind,
        reading: Reading,
        at: Instant,
    )

    fun corrected(
        tenant: TenantId,
        id: AnalysisId,
        reading: Reading,
        correction: Correction,
        at: Instant,
    )
}

enum class Refusal {
    NO_CONSENT,
    NO_PHOTO,
    NOT_FOUND,
    NOT_READ,
    WRONG_CANDIDATE,
    SPENT_TODAY,
    SPENT_THIS_MONTH,
    KEY_REUSED,
}
