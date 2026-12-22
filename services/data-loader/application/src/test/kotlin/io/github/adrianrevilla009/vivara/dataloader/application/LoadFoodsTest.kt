package io.github.adrianrevilla009.vivara.dataloader.application

import io.github.adrianrevilla009.vivara.dataloader.domain.Defect
import io.github.adrianrevilla009.vivara.dataloader.domain.LoadedFood
import io.github.adrianrevilla009.vivara.dataloader.domain.NutrientKey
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
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant

/** Everything around a load, in memory. */
private class Warehouse :
    Runs,
    Staging,
    Quarantine {
    val runs = linkedMapOf<RunId, Run>()
    val seen = mutableMapOf<RunId, Instant>()
    val staged = sortedMapOf<String, LoadedFood>()
    val sent = mutableMapOf<String, LoadedFood>()
    val refused = mutableListOf<Rejected>()
    val asked = mutableListOf<String>()
    var transaction = 0
    var announced = 0

    override fun start(run: Run): Boolean {
        val free = runs.values.none { it.source == run.source && it.state == RunState.RUNNING }
        if (free) {
            runs[run.id] = run
            seen[run.id] = run.startedAt
        }
        return free
    }

    override fun interruptSilent(
        before: Instant,
        now: Instant,
    ) = runs.values
        .filter { it.state == RunState.RUNNING && seen.getValue(it.id) < before }
        .forEach { runs[it.id] = it.copy(state = RunState.INTERRUPTED, finishedAt = now) }

    override fun progress(
        id: RunId,
        more: Tally,
        now: Instant,
    ): Boolean {
        val run = runs.getValue(id)
        runs[id] = run.copy(tally = run.tally + more)
        seen[id] = now
        return run.state == RunState.RUNNING
    }

    override fun finish(
        id: RunId,
        state: RunState,
        now: Instant,
        failure: String?,
    ) {
        runs[id] = runs.getValue(id).copy(state = state, finishedAt = now, failure = failure)
    }

    override fun find(id: RunId) = runs[id]

    override fun latest(limit: Int) = runs.values.reversed().take(limit)

    override fun put(
        source: Source,
        foods: List<LoadedFood>,
    ) = foods.forEach { food ->
        staged.merge(food.sourceId, food) { old, new ->
            if (new.edition >=
                old.edition
            ) {
                new
            } else {
                old
            }
        }
    }

    override fun unsent(
        source: Source,
        after: String,
        limit: Int,
    ): List<LoadedFood> {
        asked += after
        return staged.values
            .filter { it != sent[it.sourceId] && it.sourceId > after }
            .sortedBy { it.sourceId }
            .take(limit)
    }

    override fun markSent(
        source: Source,
        foods: List<LoadedFood>,
    ) {
        announced shouldBe transaction // else a crash in between would lose or repeat a batch
        foods.forEach { sent[it.sourceId] = it }
    }

    override fun add(
        run: RunId,
        rejected: List<Rejected>,
    ) {
        refused += rejected
    }

    override fun list(
        run: RunId,
        after: Long,
        limit: Int,
    ) = refused.filter { it.position > after }.take(limit)
}

class LoadFoodsTest {
    private val time = SteppableTimeSource(Instant.parse("2026-12-01T03:00:00Z"))
    private val house = Warehouse()
    private val batches = mutableListOf<Pair<Instant, List<String>>>()
    private val started = mutableListOf<String>()
    private val waiting = ArrayDeque<() -> Unit>()
    private var records = listOf<SourceRecord>()
    private var broken: Exception? = null
    private val feeds =
        object : Feeds {
            override fun offers(source: Source) = source == Source.USDA

            override fun read(
                source: Source,
                consume: (SourceRecord) -> Unit,
            ) {
                records.forEach(consume)
                broken?.let { throw it }
            }
        }
    private val work =
        object : Work {
            override fun <T : Any> run(work: () -> T): T {
                house.transaction++
                return work()
            }
        }
    private val load =
        LoadFoods(
            work,
            { _, _, _, command -> command() },
            feeds,
            Stores(house, house, house),
            { _, at, foods ->
                batches += at to foods.map { it.name }
                house.announced = house.transaction
            },
            { actor, run -> started += "$actor ${run.source}" },
            waiting::addLast,
            time,
        )
    private val operator = Actor.Operator(ActorId.new())

    private fun record(
        id: Int,
        name: String? = "Food $id",
        edition: Long = 1,
    ) = SourceRecord("$id", edition, name, nutrition = mapOf(NutrientKey.ENERGY to BigDecimal.TEN))

    private fun start() = load.start(operator, IdempotencyKey("${UuidV7.generate()}"), Source.USDA)

    private fun runAll() {
        start()
        waiting.removeFirst()()
    }

    @Test
    fun `everything is read, the good goes to the catalog in batches, the bad aside`() {
        records = (1..1_250).map { record(it, name = if (it % 500 == 0) null else "Food $it") }

        val id = start().getOrNull()!!
        house.runs.getValue(id).state shouldBe RunState.RUNNING
        time.advance(Duration.ofMinutes(1))
        waiting.removeFirst()()

        val run = load.latest(1).single()
        run.state shouldBe RunState.COMPLETED
        run.tally shouldBe Tally(read = 1_250, rejected = 2, sent = 1_248)
        run.finishedAt shouldBe time.now()
        batches.map { it.second.size } shouldBe List(12) { LoadFoods.BATCH } + 48
        batches.map { it.first }.distinct() shouldContainExactly listOf(run.startedAt)
        load.rejected(id, 0, 10) shouldBe
            listOf(Rejected(500, "500", Defect.NO_NAME), Rejected(1_000, "1000", Defect.NO_NAME))
        load.rejected(id, 500, 10)?.size shouldBe 1
        started shouldContainExactly listOf("$operator USDA")
    }

    @Test
    fun `every batch starts behind the one before, and every load at the beginning`() {
        records = (1_000..1_249).map { record(it) }
        runAll()
        house.asked.take(3) shouldContainExactly listOf("", "1099", "1199")

        house.asked.clear()
        runAll()
        house.asked.first() shouldBe ""
    }

    @Test
    fun `the next load sends only what is new or changed`() {
        records = listOf(record(1), record(2))
        runAll()
        records = listOf(record(1), record(2, "Better food", edition = 2), record(3))
        runAll()
        runAll()

        batches.map { it.second } shouldContainExactly
            listOf(listOf("Food 1", "Food 2"), listOf("Better food", "Food 3"))
    }

    @Test
    fun `of several editions the highest is sent, in whatever order they come`() {
        records = listOf(record(1, "New", edition = 9), record(1, "Old", edition = 3))
        runAll()

        batches.single().second shouldBe listOf("New")
    }

    @Test
    fun `a failure is reported, and the next load goes on from there`() {
        records = List(500) { record(it) }
        broken = IllegalStateException("The connection broke")
        shouldThrow<LoadFailedException> { runAll() }.cause shouldBe broken

        load.latest(1).single().state shouldBe RunState.FAILED
        load.latest(1).single().failure shouldBe "IllegalStateException: The connection broke"
        batches.size shouldBe 0

        broken = null
        runAll()
        load.latest(1).single().tally shouldBe Tally(read = 500, sent = 500)
    }

    @Test
    fun `a source is loaded once at a time, until its load falls silent`() {
        val first = start().getOrNull()!!
        time.advance(LoadFoods.HEARTBEAT.multipliedBy(4))
        start() shouldBe Outcome.failure(Refusal.ALREADY_RUNNING)
        time.advance(Duration.ofSeconds(1))

        records = listOf(record(1))
        start().getOrNull()
        house.runs.getValue(first).state shouldBe RunState.INTERRUPTED

        // The first one was only slow: it notices and leaves the field, also in what it reports.
        waiting.removeFirst()()
        house.runs.getValue(first).state shouldBe RunState.INTERRUPTED
        batches.size shouldBe 0
        waiting.removeFirst()()
        batches.size shouldBe 1
    }

    @Test
    fun `loads of a process that went away are given up`() {
        val lost = Run(RunId(UuidV7.generate()), Source.AESAN, RunState.RUNNING, time.now())
        house.start(lost)
        time.advance(Duration.ofSeconds(121))

        load.beat()

        house.runs.getValue(lost.id).state shouldBe RunState.INTERRUPTED
    }

    @Test
    fun `a load shows signs of life while it waits for its source`() {
        records = listOf(record(1))
        val id = start().getOrNull()!!
        broken = null
        load.beat()
        house.seen.getValue(id) shouldBe time.now()

        var alive = Instant.EPOCH
        val slow = records
        records =
            object : AbstractList<SourceRecord>() {
                override val size = slow.size

                override fun get(index: Int): SourceRecord {
                    time.advance(Duration.ofMinutes(10))
                    load.beat()
                    alive = house.seen.getValue(id)
                    return slow[index]
                }
            }
        waiting.removeFirst()()

        alive shouldBe Instant.parse("2026-12-01T03:10:00Z")
        load.latest(1).single().state shouldBe RunState.COMPLETED
    }

    @Test
    fun `what is not offered or unknown is refused`() {
        load.start(operator, IdempotencyKey("attempt-1"), Source.BEDCA) shouldBe Outcome.failure(Refusal.NOT_OFFERED)
        load.rejected(RunId(UuidV7.generate()), 0, 1) shouldBe null
    }
}
