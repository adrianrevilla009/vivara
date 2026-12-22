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
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration
import java.time.temporal.ChronoUnit
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

enum class Refusal { NOT_OFFERED, ALREADY_RUNNING, KEY_REUSED }

class Stores(
    val runs: Runs,
    val staging: Staging,
    val quarantine: Quarantine,
)

/** The run was given up while it was still going on, because it seemed dead. */
class RunLostException : IllegalStateException("Another run took over")

/** For the log; whoever asked for the load finds the failure on its run. */
class LoadFailedException(
    run: Run,
    cause: Exception,
) : RuntimeException("Load ${run.id} of ${run.source} failed", cause)

/**
 * Loads a source in two parts: first everything is read into the staging area,
 * then what is new or changed goes to the catalog in batches. Either part can
 * be repeated, so a load that was interrupted is simply started again.
 */
@Suppress("LongParameterList") // one port for each side of the outside world
class LoadFoods(
    private val work: Work,
    private val log: CommandLog,
    private val feeds: Feeds,
    private val stores: Stores,
    private val events: FoodEvents,
    private val trail: Trail,
    private val background: Background,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)
    private val mine = ConcurrentHashMap.newKeySet<RunId>()

    fun start(
        actor: Actor,
        key: IdempotencyKey,
        source: Source,
    ): Outcome<Refusal, RunId> {
        if (!feeds.offers(source)) return Outcome.failure(Refusal.NOT_OFFERED)
        var started: Run? = null
        val result =
            work.run {
                log.once(key, actor, source) {
                    val now = time.now().truncatedTo(ChronoUnit.MILLIS)
                    stores.runs.interruptSilent(now - SILENCE, now)
                    val run = Run(RunId(ids.next()), source, RunState.RUNNING, now)
                    if (stores.runs.start(run)) {
                        trail.started(actor, run)
                        started = run
                        Outcome.success("${run.id}")
                    } else {
                        Outcome.failure(Refusal.ALREADY_RUNNING)
                    }
                }
            }
        // After the commit: the load would not find its run before.
        started?.let { run -> background.launch { load(run) } }
        return result.map(RunId::parse)
    }

    /**
     * Shows that the runs of this process are alive, also during a long download,
     * and gives up those of processes that went away. Call it every [HEARTBEAT].
     */
    fun beat() {
        mine.forEach { id -> work.run { stores.runs.progress(id, Tally(), time.now()) } }
        work.run { stores.runs.interruptSilent(time.now() - SILENCE, time.now()) }
    }

    fun latest(limit: Int): List<Run> = work.run { stores.runs.latest(limit) }

    fun rejected(
        run: RunId,
        after: Long,
        limit: Int,
    ): List<Rejected>? =
        work
            .run {
                Optional.ofNullable(stores.runs.find(run)).map { stores.quarantine.list(run, after, limit) }
            }.orElse(null)

    @Suppress("TooGenericExceptionCaught") // whatever stops a load is reported on its run
    private fun load(run: Run) {
        mine += run.id
        try {
            stage(run)
            send(run)
            finish(run, RunState.COMPLETED)
        } catch (_: RunLostException) {
            // The run that took over reports for both.
        } catch (failure: Exception) {
            finish(run, RunState.FAILED, failure.javaClass.simpleName + ": " + failure.message.orEmpty().take(MESSAGE))
            throw LoadFailedException(run, failure)
        } finally {
            mine -= run.id
        }
    }

    private fun stage(run: Run) {
        val chunk = ArrayList<SourceRecord>(CHUNK)
        var position = 0L

        fun flush() {
            stageChunk(run, position - chunk.size, chunk)
            chunk.clear()
        }
        feeds.read(run.source) { record ->
            chunk += record
            position++
            if (chunk.size == CHUNK) flush()
        }
        flush()
    }

    private fun stageChunk(
        run: Run,
        before: Long,
        records: List<SourceRecord>,
    ) {
        val foods = mutableListOf<LoadedFood>()
        val rejected = mutableListOf<Rejected>()
        records.forEachIndexed { index, record ->
            when (val result = LoadedFood.of(record)) {
                is Outcome.Success -> foods += result.value
                is Outcome.Failure -> rejected += Rejected.at(before + index + 1, record.sourceId, result.error)
            }
        }
        work.run {
            stores.staging.put(run.source, foods)
            stores.quarantine.add(run.id, rejected)
            progress(run, Tally(read = records.size.toLong(), rejected = rejected.size.toLong()))
        }
    }

    /**
     * The event and the note that it was sent commit together, so no batch is lost or forgotten.
     * Each batch starts behind the one before: starting over, the database would read again
     * past everything that was just sent, which makes every batch slower than the last.
     */
    private fun send(run: Run) {
        var last = ""
        do {
            val sent =
                work.run {
                    val foods = stores.staging.unsent(run.source, last, BATCH)
                    if (foods.isNotEmpty()) {
                        events.loaded(run.source, run.startedAt, foods)
                        stores.staging.markSent(run.source, foods)
                        last = foods.last().sourceId
                    }
                    progress(run, Tally(sent = foods.size.toLong()))
                    foods.size
                }
        } while (sent > 0)
    }

    private fun progress(
        run: Run,
        more: Tally,
    ) {
        if (!stores.runs.progress(run.id, more, time.now())) throw RunLostException()
    }

    private fun finish(
        run: Run,
        state: RunState,
        failure: String? = null,
    ) = work.run { stores.runs.finish(run.id, state, time.now(), failure) }

    companion object {
        /** The most foods one event carries. */
        const val BATCH = 100
        private const val CHUNK = 500
        private const val MESSAGE = 200
        val HEARTBEAT: Duration = Duration.ofSeconds(30)
        private val SILENCE = HEARTBEAT.multipliedBy(4)
    }
}
