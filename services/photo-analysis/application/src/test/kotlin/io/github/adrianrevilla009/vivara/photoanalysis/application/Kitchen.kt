package io.github.adrianrevilla009.vivara.photoanalysis.application

import io.github.adrianrevilla009.vivara.photoanalysis.domain.Analysis
import io.github.adrianrevilla009.vivara.photoanalysis.domain.AnalysisId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Confidence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Correction
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Effort
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodName
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Grams
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Plan
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import io.github.adrianrevilla009.vivara.photoanalysis.domain.State
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Usage
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Verdict
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** Everything around the use cases, in memory. [Work] rolls nothing back: refusals must come before changes. */
class Kitchen {
    var now: Instant = Instant.parse("2026-12-31T23:00:00Z")
    val time = TimeSource { now }
    val gym = TenantId.new()
    val ana = RequestContext(gym, Actor.User(ActorId.new()))

    val model = ScriptedModel()
    val events = mutableListOf<Any>()
    var spent = Micros.NOTHING
    var most = Micros(1_000_000)
    var consent: Int? = CONSENT_VERSION
    var plan: Plan? = null
    val used = mutableMapOf<LocalDate, Int>()
    var usedByOthers = 0
    val rows = mutableMapOf<AnalysisId, Analysis>()
    val waiting = linkedMapOf<AnalysisId, Ticket>()

    /** Whether the code under test is inside a transaction right now. */
    var isInside = false
        private set

    class Ticket(
        val photo: Photo?,
        var next: Instant,
        var attempts: Int = 0,
    )

    private val work =
        object : Work {
            override fun <T : Any> run(
                tenant: TenantId,
                person: ActorId,
                work: () -> T,
            ): T = inside(work)

            override fun <T : Any> run(
                tenant: TenantId,
                work: () -> T,
            ): T = inside(work)

            override fun <T : Any> asPerson(
                person: ActorId,
                work: () -> T,
            ): T = inside(work)
        }

    private fun <T> inside(work: () -> T): T {
        check(!isInside) { "One transaction at a time" }
        isInside = true
        try {
            return work()
        } finally {
            isInside = false
        }
    }

    private val answers = mutableMapOf<IdempotencyKey, Pair<Any, String>>()
    private val log =
        CommandLog { _, key, fingerprint, command ->
            val known = answers[key]
            when {
                known == null -> command().also { if (it is Outcome.Success) answers[key] = fingerprint to it.value }
                known.first == fingerprint -> Outcome.success(known.second)
                else -> Outcome.failure(Refusal.KEY_REUSED)
            }
        }

    private val analyses =
        object : Analyses {
            override fun find(id: AnalysisId) = rows[id]

            override fun answered(fingerprint: String) =
                rows.values
                    .firstOrNull { it.fingerprint == fingerprint && it.state is State.Read }

            override fun add(analysis: Analysis) {
                check(analysis.id !in rows)
                rows[analysis.id] = analysis
            }

            override fun save(analysis: Analysis) {
                rows[analysis.id] = analysis
            }

            override fun judge(
                id: AnalysisId,
                verdict: Verdict,
            ): Boolean {
                val row = rows.getValue(id)
                if (row.verdict == null) rows[id] = row.copy(verdict = verdict)
                return row.verdict == null
            }

            override fun remove(id: AnalysisId) {
                rows -= id
            }

            override fun removeAll(until: Instant?) {
                rows.values.removeIf { until == null || it.askedAt <= until }
                waiting.keys.retainAll(rows.keys)
            }
        }

    private val jobs =
        object : Jobs {
            override fun due(
                now: Instant,
                limit: Int,
            ) = waiting
                .filterValues { it.next <= now }
                .keys
                .take(limit)
                .map { Waiting(gym, ana.person, it) }

            override fun add(
                id: AnalysisId,
                photo: Photo?,
                at: Instant,
            ) {
                waiting[id] = Ticket(photo, at)
            }

            override fun claim(
                id: AnalysisId,
                now: Instant,
                until: Instant,
            ) = waiting[id]?.takeIf { it.next <= now }?.run {
                next = until
                ++attempts
            }

            override fun photoOf(id: AnalysisId) = waiting[id]?.photo

            override fun postpone(
                id: AnalysisId,
                until: Instant,
            ) {
                waiting[id]?.next = until
            }

            override fun remove(id: AnalysisId) {
                waiting -= id
            }

            override fun forgetOld() = rows.values.count { it.askedAt < now - Duration.ofDays(90) }
        }

    private val usage =
        object : UsageBook {
            override fun open(
                person: ActorId,
                day: LocalDate,
            ) = Usage(used[day] ?: 0, used.values.sum() + usedByOthers)

            override fun look(
                person: ActorId,
                day: LocalDate,
            ) = open(person, day)

            override fun count(
                person: ActorId,
                day: LocalDate,
                by: Int,
            ) {
                used[day] = (used[day] ?: 0) + by
            }

            override fun spend(
                month: YearMonth,
                cost: Micros,
            ) {
                events += month
                spent += cost
            }

            override fun spentIn(month: YearMonth) = spent
        }

    private val plans =
        object : Plans {
            override fun current() = plan

            override fun record(
                plan: Plan,
                at: Instant,
            ) {
                this@Kitchen.plan = plan
            }
        }

    private var decided = Instant.EPOCH
    private val consents =
        object : Consents {
            override fun agreedTo() = consent

            override fun record(
                person: ActorId,
                version: Int?,
                at: Instant,
            ): Boolean {
                if (at < decided) return false
                decided = at
                consent = version
                return true
            }
        }

    private val published =
        object : AnalysisEvents {
            override fun analyzed(
                tenant: TenantId,
                id: AnalysisId,
                kind: Kind,
                reading: Reading,
                at: Instant,
            ) {
                events += id
            }

            override fun corrected(
                tenant: TenantId,
                id: AnalysisId,
                reading: Reading,
                correction: Correction,
                at: Instant,
            ) {
                events += correction
            }
        }

    /** How many files were read. */
    var opened = 0
        private set

    /** Any file but an empty one is a photo. */
    private val photos =
        Photos { _, file ->
            opened++
            file.takeIf { it.isNotEmpty() }?.let(::Photo)
        }

    private val desk = Desk(analyses, jobs, usage, plans, consents)
    val ask = AskAboutFood(work, log, desk, photos, model, published, time)
    val follow = FollowOthers(work, desk)
    val read get() = ReadFood(work, desk, model, published, most, time)

    /** Answers with what the test wrote down, one answer after another; the last one stays. */
    inner class ScriptedModel : FoodModel {
        override var name = "small-model"
        override var price = Micros.NOTHING
        val asked = mutableListOf<Question>()
        var script: List<() -> List<Candidate>> = listOf({ listOf(EGG) })
        var cost = Micros.NOTHING

        override fun promptOf(kind: Kind) = "${kind.name.lowercase()}/v1"

        override fun read(question: Question): Reading {
            check(!isInside) { "Models are never asked inside a transaction" }
            asked += question
            val candidates = script[(asked.size - 1).coerceAtMost(script.size - 1)]()
            return Reading(name, "photo/v1", candidates, Effort(10, 20, 30, cost))
        }
    }

    companion object {
        val EGG = Candidate(FoodName.of("Egg")!!, Grams(60), Confidence(90))
        val BREAD = Candidate(FoodName.of("Bread")!!, Grams(40), Confidence(50))
    }
}
