package io.github.adrianrevilla009.vivara.dataloader.application

import io.github.adrianrevilla009.vivara.dataloader.domain.LoadedFood
import io.github.adrianrevilla009.vivara.dataloader.domain.Rejected
import io.github.adrianrevilla009.vivara.dataloader.domain.Run
import io.github.adrianrevilla009.vivara.dataloader.domain.RunId
import io.github.adrianrevilla009.vivara.dataloader.domain.RunState
import io.github.adrianrevilla009.vivara.dataloader.domain.Source
import io.github.adrianrevilla009.vivara.dataloader.domain.SourceRecord
import io.github.adrianrevilla009.vivara.dataloader.domain.Tally
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import java.time.Instant

/** Runs work in one transaction of the platform: foods for everybody belong to no tenant. */
interface Work {
    fun <T : Any> run(work: () -> T): T
}

/** Runs a command once per key, unless it refuses; call it inside [Work]. */
fun interface CommandLog {
    fun once(
        key: IdempotencyKey,
        actor: Actor,
        source: Source,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String>
}

/** The outside world. */
interface Feeds {
    /** Whether this installation loads the source. */
    fun offers(source: Source): Boolean

    /** Reads the whole source, one record at a time; nothing is kept in memory. */
    fun read(
        source: Source,
        consume: (SourceRecord) -> Unit,
    )
}

interface Runs {
    /** False when the source is being loaded already. */
    fun start(run: Run): Boolean

    /** Gives up runs that have shown no sign of life since [before]. */
    fun interruptSilent(
        before: Instant,
        now: Instant,
    )

    /** Adds to the tally and shows a sign of life. False when the run was given up meanwhile. */
    fun progress(
        id: RunId,
        more: Tally,
        now: Instant,
    ): Boolean

    fun finish(
        id: RunId,
        state: RunState,
        now: Instant,
        failure: String? = null,
    )

    fun find(id: RunId): Run?

    /** Newest first. */
    fun latest(limit: Int): List<Run>
}

/** Between the source and the catalog: what was read, and what of it the catalog already has. */
interface Staging {
    /** Keeps the highest edition of each food. */
    fun put(
        source: Source,
        foods: List<LoadedFood>,
    )

    /** Everything is there. Call it before asking what is unsent. */
    fun complete()

    /** Foods that differ from what was sent last. */
    fun unsent(
        source: Source,
        limit: Int,
    ): List<LoadedFood>

    fun markSent(
        source: Source,
        foods: List<LoadedFood>,
    )
}

interface Quarantine {
    fun add(
        run: RunId,
        rejected: List<Rejected>,
    )

    /** In the order of the source, behind [after]. */
    fun list(
        run: RunId,
        after: Long,
        limit: Int,
    ): List<Rejected>
}

fun interface FoodEvents {
    fun loaded(
        source: Source,
        loadedAt: Instant,
        foods: List<LoadedFood>,
    )
}

fun interface Trail {
    fun started(
        actor: Actor,
        run: Run,
    )
}

/** Does work after the caller has got an answer, and logs how it failed. */
fun interface Background {
    fun launch(work: () -> Unit)
}
