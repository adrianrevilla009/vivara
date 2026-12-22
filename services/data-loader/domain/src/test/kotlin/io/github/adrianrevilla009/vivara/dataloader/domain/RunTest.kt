package io.github.adrianrevilla009.vivara.dataloader.domain

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class RunTest {
    @Test
    fun `a run starts running, with nothing counted`() {
        val start = Instant.parse("2026-12-01T03:00:00Z")
        val run = Run(RunId(UUID(0, 1)), Source.USDA, RunState.RUNNING, start)

        run.tally shouldBe Tally(read = 0, rejected = 0, sent = 0)
        listOf(run.finishedAt, run.failure) shouldBe listOf(null, null)
        run.copy(state = RunState.COMPLETED, finishedAt = start).startedAt shouldBe start
    }

    @Test
    fun `a rejected record says where it was and why`() {
        val rejected = Rejected(position = 3, sourceId = "gtin:1", defect = Defect.NO_NAME)

        Rejected.at(3, "gtin:1\u0000", Defect.NO_NAME) shouldBe rejected
        Rejected.at(1, "x".repeat(50), Defect.NO_ID).sourceId.length shouldBe 40
        listOf(rejected.position, rejected.sourceId, rejected.defect) shouldBe listOf(3L, "gtin:1", Defect.NO_NAME)
    }
}
