package io.github.adrianrevilla009.vivara.training.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.training.domain.Benchmark
import io.github.adrianrevilla009.vivara.training.domain.ChallengeResult
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Place
import io.github.adrianrevilla009.vivara.training.domain.ResultId
import io.github.adrianrevilla009.vivara.training.domain.Score
import io.github.adrianrevilla009.vivara.training.domain.Scoring
import io.github.adrianrevilla009.vivara.training.domain.Wod
import io.github.adrianrevilla009.vivara.training.domain.WodId
import io.github.adrianrevilla009.vivara.training.domain.rank
import java.time.LocalDate

/** The workout of the day, and what each did in it. */
class RunWods(
    private val work: Work,
    private val log: CommandLog,
    private val wods: Wods,
    private val results: Results,
    private val consents: Consents,
    time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** With the caller's own result. */
    fun between(
        context: RequestContext,
        from: LocalDate,
        to: LocalDate,
    ): List<Pair<Wod, ChallengeResult?>> =
        work.run(context.tenantId, context.person) {
            wods.between(from, to).map { it to results.mine(Challenge.OfTheDay(it.id)).firstOrNull() }
        }

    /** [wod] gets its id here. */
    fun publish(
        context: RequestContext,
        key: IdempotencyKey,
        wod: (WodId) -> Wod,
    ): Outcome<Refusal, WodId> =
        context.ifStaff {
            work.run(context.tenantId, context.person) {
                val same = wod(WodId(NO_ID))
                log
                    .once(
                        context.tenantId,
                        key,
                        Fingerprint.of(context.actor, "wod", "$same ${same.text.value}"),
                    ) {
                        if (wods.between(same.on, same.on).size >= MOST_OF_A_DAY) {
                            refused(Refusal.TOO_MANY)
                        } else {
                            val id = WodId(ids.next())
                            wods.add(wod(id))
                            Outcome.success("$id")
                        }
                    }.map(WodId::parse)
            }
        }

    fun withdraw(
        context: RequestContext,
        id: WodId,
    ): Outcome<Refusal, Unit> =
        context.ifStaff {
            work.run(context.tenantId, context.person) {
                if (wods.remove(id)) Outcome.success(Unit) else refused(Refusal.NOT_FOUND)
            }
        }

    /** The last word counts: there is one result for each person. */
    fun note(
        context: RequestContext,
        id: WodId,
        score: Score,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            val wod = wods.find(id)
            when {
                wod == null -> {
                    refused(Refusal.NOT_FOUND)
                }

                !consents.hold(context.person) -> {
                    refused(Refusal.NO_CONSENT)
                }

                else -> {
                    removeMine(id)
                    val result = ChallengeResult(ResultId(ids.next()), context.person, wod.on, score)
                    Outcome.success(results.add(Challenge.OfTheDay(id), result))
                }
            }
        }

    fun forget(
        context: RequestContext,
        id: WodId,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            if (removeMine(id)) Outcome.success(Unit) else refused(Refusal.NOT_FOUND)
        }

    private fun removeMine(id: WodId): Boolean {
        val challenge = Challenge.OfTheDay(id)
        return results.mine(challenge).count { results.remove(challenge, it.id) } > 0
    }

    companion object {
        const val MOST_OF_A_DAY = 10
    }
}

/** Results of well-known workouts and races; a person has many of each. */
class KeepBenchmarks(
    private val work: Work,
    private val log: CommandLog,
    private val results: Results,
    private val consents: Consents,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun mine(
        context: RequestContext,
        benchmark: Benchmark,
    ): List<ChallengeResult> =
        work.run(context.tenantId, context.person) { results.mine(Challenge.Known(benchmark)).take(SHOWN) }

    /** With [splits] the time is their sum, else [score] says it. */
    fun note(
        context: RequestContext,
        key: IdempotencyKey,
        benchmark: Benchmark,
        attempt: Attempt,
    ): Outcome<Refusal, ResultId> =
        work.run(context.tenantId, context.person) {
            val same = Fingerprint.of(context.actor, "benchmark", "$benchmark $attempt")
            log.once(context.tenantId, key, same) { add(context, benchmark, attempt) }.map(ResultId::parse)
        }

    private fun add(
        context: RequestContext,
        benchmark: Benchmark,
        attempt: Attempt,
    ): Outcome<Refusal, String> {
        val value = if (attempt.splits.isEmpty()) attempt.value else benchmark.totalOf(attempt.splits)
        return when {
            !consents.hold(context.person) -> {
                refused(Refusal.NO_CONSENT)
            }

            value == null || value > Score.MOST -> {
                refused(Refusal.WRONG_SCORE)
            }

            attempt.on > time.latestDay() -> {
                refused(Refusal.IN_THE_FUTURE)
            }

            else -> {
                val id = ResultId(ids.next())
                val score = Score(value, attempt.finished, attempt.scaled)
                val result = ChallengeResult(id, context.person, attempt.on, score, attempt.splits)
                results.add(Challenge.Known(benchmark), result)
                Outcome.success("$id")
            }
        }
    }

    fun forget(
        context: RequestContext,
        benchmark: Benchmark,
        id: ResultId,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            if (results.remove(Challenge.Known(benchmark), id)) Outcome.success(Unit) else refused(Refusal.NOT_FOUND)
        }

    companion object {
        const val SHOWN = 100
    }
}

/** What somebody did in a benchmark. */
data class Attempt(
    val on: LocalDate,
    val value: Long?,
    val finished: Boolean = true,
    val scaled: Boolean = false,
    val splits: List<Int> = emptyList(),
)

data class Leaderboard(
    val scoring: Scoring,
    val places: List<Place>,
)

/** Who did best, among those who chose to be seen. */
class ShowLeaderboards(
    private val work: Work,
    private val wods: Wods,
    private val results: Results,
    private val visibility: Visibility,
    private val consents: Consents,
) {
    fun ofWod(
        context: RequestContext,
        id: WodId,
    ): Outcome<Refusal, Leaderboard> =
        work.run(context.tenantId, context.person) {
            wods.find(id)?.let { Outcome.success(board(it.scoring, Challenge.OfTheDay(id))) }
                ?: refused(Refusal.NOT_FOUND)
        }

    fun ofBenchmark(
        context: RequestContext,
        benchmark: Benchmark,
    ): Leaderboard = work.run(context.tenantId, context.person) { board(benchmark.scoring, Challenge.Known(benchmark)) }

    private fun board(
        scoring: Scoring,
        challenge: Challenge,
    ) = Leaderboard(scoring, scoring.rank(results.shown(challenge)).take(MOST))

    /** The name others read; null while nobody sees anything. */
    fun visibleAs(context: RequestContext): Outcome<Refusal, Label?> =
        work.run(context.tenantId, context.person) { Outcome.success(visibility.mine()) }

    fun change(
        context: RequestContext,
        shown: Boolean,
        name: Label?,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            when {
                // Hiding always works.
                !shown -> Outcome.success(visibility.change(context.person, null))

                !consents.hold(context.person) -> refused(Refusal.NO_CONSENT)

                name == null -> refused(Refusal.NO_NAME)

                else -> Outcome.success(visibility.change(context.person, name))
            }
        }

    companion object {
        const val MOST = 100
    }
}
