package io.github.adrianrevilla009.vivara.photoanalysis.application

import io.github.adrianrevilla009.vivara.photoanalysis.domain.Allowance
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Analysis
import io.github.adrianrevilla009.vivara.photoanalysis.domain.AnalysisId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Language
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Plan
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Sentence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.State
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Usage
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Verdict
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.HexFormat

/** What belongs to a question. */
class Desk(
    val analyses: Analyses,
    val jobs: Jobs,
    val usage: UsageBook,
    val plans: Plans,
    val consents: Consents,
)

/** People ask what they are eating, look at the answer and say what is right. Models answer in [ReadFood]. */
@Suppress("LongParameterList") // its ports
class AskAboutFood(
    private val work: Work,
    private val log: CommandLog,
    private val desk: Desk,
    private val photos: Photos,
    private val model: FoodModel,
    private val events: AnalysisEvents,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    @Suppress("ReturnCount") // two refusals before the work
    fun photo(
        context: RequestContext,
        key: IdempotencyKey,
        file: ByteArray,
        language: Language,
    ): Outcome<Refusal, AnalysisId> {
        // Reading a photo takes memory, so it is not done for somebody who may not ask.
        val mayAsk = work.run(context.tenantId, context.person) { desk.consents.allowKeeping() }
        if (!mayAsk) return Outcome.failure(Refusal.NO_CONSENT)
        val photo = photos.prepare(context.person, file) ?: return Outcome.failure(Refusal.NO_PHOTO)
        val content = "${language.code} ${digest(photo.jpeg)}"
        return ask(context, key, Kind.PHOTO, content) { id, fingerprint ->
            Outcome.success(
                Analysis(id, context.person, Kind.PHOTO, language, null, null, fingerprint, time.now()) to photo,
            )
        }
    }

    /** With [after] the sentence corrects the answer of another analysis. */
    fun sentence(
        context: RequestContext,
        key: IdempotencyKey,
        sentence: Sentence,
        language: Language,
        after: AnalysisId?,
    ): Outcome<Refusal, AnalysisId> =
        ask(context, key, Kind.SENTENCE, "${language.code} $after $sentence") { id, fingerprint ->
            val isMissing = after != null && desk.analyses.find(after)?.state !is State.Read
            if (isMissing) {
                Outcome.failure(Refusal.NOT_FOUND)
            } else {
                Outcome.success(
                    Analysis(id, context.person, Kind.SENTENCE, language, sentence, after, fingerprint, time.now())
                        to null,
                )
            }
        }

    private fun ask(
        context: RequestContext,
        key: IdempotencyKey,
        kind: Kind,
        content: String,
        analysis: (AnalysisId, String) -> Outcome<Refusal, Pair<Analysis, Photo?>>,
    ): Outcome<Refusal, AnalysisId> {
        val fingerprint = digest("${model.name} ${model.promptOf(kind)} $content".toByteArray())
        return work
            .run(context.tenantId, context.person) {
                // Without the model: a client may repeat its request while a new one is rolled out.
                log.once(context.tenantId, key, Fingerprint.of(context.actor, "ask", kind.name, content)) {
                    if (desk.consents.allowKeeping()) {
                        analysis(AnalysisId(ids.next()), fingerprint).flatMap { (new, photo) -> enqueue(new, photo) }
                    } else {
                        Outcome.failure(Refusal.NO_CONSENT)
                    }
                }
            }.map(AnalysisId::parse)
    }

    /** The same question gets the same answer at once, and it does not count. */
    private fun enqueue(
        new: Analysis,
        photo: Photo?,
    ): Outcome<Refusal, String> {
        val known = desk.analyses.answered(new.fingerprint)
        if (known != null) return Outcome.success("${known.id}")
        val allowance = allowanceWith(desk.usage.open(new.person, new.askedAt.day()))
        return when {
            allowance.leftToday == 0 -> {
                Outcome.failure(Refusal.SPENT_TODAY)
            }

            allowance.isSpent -> {
                Outcome.failure(Refusal.SPENT_THIS_MONTH)
            }

            else -> {
                desk.usage.count(new.person, new.askedAt.day(), 1)
                desk.analyses.add(new)
                desk.jobs.add(new.id, photo, new.askedAt)
                Outcome.success("${new.id}")
            }
        }
    }

    private fun allowanceWith(usage: Usage) = Allowance(desk.plans.current() ?: Plan.STARTER, usage)

    fun allowance(context: RequestContext): Allowance =
        work.run(context.tenantId, context.person) {
            allowanceWith(desk.usage.look(context.person, time.now().day()))
        }

    fun find(
        context: RequestContext,
        id: AnalysisId,
    ): Outcome<Refusal, Analysis> =
        work.run(context.tenantId, context.person) {
            desk.analyses.find(id)?.let { Outcome.success(it) } ?: Outcome.failure(Refusal.NOT_FOUND)
        }

    /** Keeps what the person really ate. The first verdict counts; repeats change nothing. */
    fun judge(
        context: RequestContext,
        id: AnalysisId,
        verdict: Verdict,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            val analysis = desk.analyses.find(id)
            val reading = (analysis?.state as? State.Read)?.reading
            val correction = verdict.comparedTo(analysis?.candidates.orEmpty())
            when {
                analysis == null -> {
                    Outcome.failure(Refusal.NOT_FOUND)
                }

                reading == null -> {
                    Outcome.failure(Refusal.NOT_READ)
                }

                correction == null -> {
                    Outcome.failure(Refusal.WRONG_CANDIDATE)
                }

                else -> {
                    if (desk.analyses.judge(id, verdict)) {
                        events.corrected(context.tenantId, id, reading, correction, verdict.at)
                    }
                    Outcome.success(Unit)
                }
            }
        }

    /** Allowed without the consent too: people can always take their data back. */
    fun remove(
        context: RequestContext,
        id: AnalysisId,
    ) {
        work.run(context.tenantId, context.person) {
            desk.jobs.remove(id)
            desk.analyses.remove(id)
        }
    }

    private fun digest(content: ByteArray) =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content))
}

internal fun Instant.day(): LocalDate = atOffset(ZoneOffset.UTC).toLocalDate()

/** The text about health data people must have agreed to. Raise it with `Purpose.HEALTH_DATA` of identity. */
const val CONSENT_VERSION = 1

internal fun Consents.allowKeeping() = agreedTo()?.let { it >= CONSENT_VERSION } ?: false

/** What a sentence corrects. */
internal fun Analyses.candidatesOf(id: AnalysisId?): List<Candidate> = id?.let(::find)?.candidates.orEmpty()

/** The signed-in person. Only people call this service, so anything else is a programming error. */
internal val RequestContext.person: ActorId get() = (actor as Actor.User).id

/** Remembers what people agreed to in the identity service, and what tenants pay. */
class FollowOthers(
    private val work: Work,
    private val desk: Desk,
) {
    /** Who takes the consent back takes all their analyses with it. */
    fun consent(
        person: ActorId,
        version: Int?,
        at: Instant,
    ) {
        work.asPerson(person) {
            val isNewest = desk.consents.record(person, version, at)
            // An old no that arrives late still holds for what was asked before it.
            if (version == null) desk.analyses.removeAll(at.takeUnless { isNewest })
        }
    }

    fun plan(
        tenant: TenantId,
        plan: Plan,
        at: Instant,
    ) = work.run(tenant) { desk.plans.record(plan, at) }
}
