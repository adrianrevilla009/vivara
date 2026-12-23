package io.github.adrianrevilla009.vivara.photoanalysis.application

import io.github.adrianrevilla009.vivara.photoanalysis.domain.Analysis
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Failure
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Optional

/** Hands the questions that wait to a model, one after another, and keeps what it says. */
class ReadFood(
    private val work: Work,
    private val desk: Desk,
    private val model: FoodModel,
    private val events: AnalysisEvents,
    /** For all tenants together in a calendar month. */
    private val mostPerMonth: Micros,
    private val time: TimeSource,
) {
    /** Analyses are kept for a while so that people can correct them, not forever. */
    fun forgetOld(): Int = desk.jobs.forgetOld()

    private class Job(
        val analysis: Analysis,
        val question: Question,
        val attempt: Int,
    )

    /** Returns how many it looked at, so that the caller goes on while there are some. */
    fun readDue(): Int =
        desk.jobs
            .due(time.now(), BATCH)
            .onEach(::read)
            .size

    private fun read(waiting: Waiting) = claim(waiting).ifPresent { answer(waiting, it) }

    private fun answer(
        waiting: Waiting,
        job: Job,
    ) {
        val hopeless = Failure.NO_ANSWER.takeIf { job.attempt > ATTEMPTS } ?: Failure.BUDGET.takeUnless { isPayable() }
        if (hopeless != null) {
            fail(waiting, hopeless, counts = false)
            return
        }
        try {
            val reading = model.read(job.question)
            keep(waiting, reading)
        } catch (failure: ModelFailure) {
            when {
                failure.isTemporary && job.attempt < ATTEMPTS -> {
                    val pause = PAUSE.multipliedBy(job.attempt.toLong())
                    within(waiting) {
                        desk.usage.spend(time.now().month(), failure.cost)
                        desk.jobs.postpone(waiting.id, time.now() + pause)
                    }
                }

                else -> {
                    fail(waiting, Failure.NO_ANSWER, failure.wasAnswered, failure.cost)
                }
            }
        }
    }

    /** Empty when somebody else has it, or it was taken back. */
    private fun claim(waiting: Waiting): Optional<Job> =
        within(waiting) {
            val now = time.now()
            val attempt = desk.jobs.claim(waiting.id, now, now + CLAIM)
            val analysis = attempt?.let { desk.analyses.find(waiting.id) }
            val question = analysis?.let(::questionOf)
            Optional.ofNullable(question?.let { Job(analysis, it, attempt) })
        }

    private fun questionOf(analysis: Analysis): Question? =
        when (analysis.kind) {
            Kind.PHOTO -> {
                desk.jobs.photoOf(analysis.id)?.let { Question.OfPhoto(it, analysis.language) }
            }

            Kind.SENTENCE -> {
                analysis.sentence?.let {
                    Question.OfSentence(it, desk.analyses.candidatesOf(analysis.after), analysis.language)
                }
            }
        }

    private fun isPayable() =
        model.price == Micros.NOTHING || desk.usage.spentIn(time.now().month()) + model.price <= mostPerMonth

    private fun keep(
        waiting: Waiting,
        reading: Reading,
    ) {
        within<Unit>(waiting) {
            val now = time.now()
            // It was paid for, also when nobody wants it any more.
            desk.usage.spend(now.month(), reading.effort.cost)
            desk.analyses.find(waiting.id)?.read(reading, now)?.let {
                desk.analyses.save(it)
                desk.jobs.remove(it.id)
                events.analyzed(waiting.tenant, it.id, it.kind, reading, now)
            }
        }
    }

    /** An outage is not the person's fault, so the question does not count. */
    private fun fail(
        waiting: Waiting,
        why: Failure,
        counts: Boolean,
        cost: Micros = Micros.NOTHING,
    ) {
        within<Unit>(waiting) {
            val now = time.now()
            desk.usage.spend(now.month(), cost)
            desk.analyses.find(waiting.id)?.fail(why, now)?.let {
                desk.analyses.save(it)
                if (!counts) desk.usage.count(it.person, it.askedAt.day(), -1)
                desk.jobs.remove(it.id)
            }
        }
    }

    private fun <T : Any> within(
        waiting: Waiting,
        work: () -> T,
    ): T = this.work.run(waiting.tenant, waiting.person, work)

    companion object {
        const val BATCH = 5
        const val ATTEMPTS = 3
        val PAUSE: Duration = Duration.ofSeconds(20)

        /** Longer than a model may take, so that nobody else begins the same work. */
        val CLAIM: Duration = Duration.ofMinutes(10)
    }
}

private fun Instant.month(): YearMonth = YearMonth.from(atOffset(ZoneOffset.UTC))
