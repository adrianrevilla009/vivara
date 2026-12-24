package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.training.domain.ExerciseId
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Mark
import io.github.adrianrevilla009.vivara.training.domain.Measure
import io.github.adrianrevilla009.vivara.training.domain.Record
import io.github.adrianrevilla009.vivara.training.domain.Source
import io.github.adrianrevilla009.vivara.training.domain.Workout
import io.github.adrianrevilla009.vivara.training.domain.WorkoutId
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

class OutboxTrainingEventsTest {
    private val sent = mutableListOf<OutboxEvent>()
    private val outbox = mockk<Outbox> { every { append(capture(sent)) } returns Unit }
    private val events = OutboxTrainingEvents(outbox)
    private val gym = TenantId.new()
    private val leo = ActorId.new()
    private val at = Instant.parse("2027-01-11T09:00:00Z")
    private val on = LocalDate.parse("2027-01-10")
    private val id = WorkoutId(UuidV7.generate())

    @Test
    fun `the news say that there is a workout or a record, not what it was`() {
        val run = Workout(id, leo, on, checkNotNull(Label.of("Run")), emptyList(), source = Source.GPX)
        val squat = ExerciseId(UuidV7.generate())
        events.logged(gym, run, at)
        events.best(gym, leo, Record(Mark(squat, Measure.WEIGHT, 5), 100_000, on, id), at)

        sent.map { listOf(it.tenantId, it.stream, it.key, it.type) } shouldBe
            listOf("WorkoutLogged", "RecordSet").map { listOf(gym, "training.workout.v1", "$leo", it) }
        val logged = AvroEventCodec.load("events/workout-logged/v1").decode(sent.first().payload)
        logged.schema.fields.associate { it.name() to "${logged[it.name()]}" } shouldBe
            mapOf(
                "workoutId" to "$id",
                "personId" to "$leo",
                "on" to "${on.toEpochDay()}",
                "imported" to "true",
                "occurredAt" to "${at.toEpochMilli()}",
            )
        val best = AvroEventCodec.load("events/record-set/v1").decode(sent.last().payload)
        best.schema.fields.associate { it.name() to "${best[it.name()]}" } shouldBe
            mapOf(
                "workoutId" to "$id",
                "personId" to "$leo",
                "exerciseId" to "$squat",
                "on" to "${on.toEpochDay()}",
                "occurredAt" to "${at.toEpochMilli()}",
            )
    }
}
