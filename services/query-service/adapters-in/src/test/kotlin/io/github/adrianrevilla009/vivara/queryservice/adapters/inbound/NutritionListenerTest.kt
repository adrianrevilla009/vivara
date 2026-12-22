package io.github.adrianrevilla009.vivara.queryservice.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.queryservice.application.FollowNutrition
import io.github.adrianrevilla009.vivara.queryservice.domain.DiaryDay
import io.github.adrianrevilla009.vivara.queryservice.domain.NutrientKey
import io.github.adrianrevilla009.vivara.queryservice.domain.Nutrients
import io.github.adrianrevilla009.vivara.queryservice.domain.Target
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.string.shouldNotContain
import io.mockk.confirmVerified
import io.mockk.mockk
import io.mockk.verify
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

class NutritionListenerTest {
    private val nutrition = mockk<FollowNutrition>(relaxed = true)
    private val listener = NutritionListener(nutrition)
    private val gym = TenantId.new()
    private val ana = ActorId.new()
    private val monday = LocalDate.of(2026, 11, 30)
    private val energy = Nutrients(mapOf(NutrientKey("energyKcal") to BigDecimal("861.5")))

    private fun send(
        type: String,
        schema: String,
        vararg fields: Pair<String, Any?>,
    ) {
        val codec = AvroEventCodec.load("events/$schema/v1")
        val event = GenericRecordBuilder(codec.schema).set("personId", "$ana").set("occurredAt", 1L)
        fields.forEach { (name, value) -> event.set(name, value) }
        val record = ConsumerRecord<String, ByteArray?>("topic", 0, 0, "$ana", codec.encode(event.build()))
        mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to "$gym", "type" to type)
            .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
        listener.on(record)
    }

    private fun sendDay(
        amount: String = "861.5",
        type: String = "DiaryDayChanged",
    ) = send(
        type,
        "diary-day-changed",
        "date" to "2026-11-30",
        "revision" to 7L,
        "entries" to 2,
        "totals" to mapOf("energyKcal" to amount),
        "incomplete" to listOf("ironMg"),
    )

    @Test
    fun `a changed day is saved for its person`() {
        sendDay()

        verify { nutrition.day(gym, ana, DiaryDay(monday, 7, 2, energy, setOf(NutrientKey("ironMg")))) }
    }

    @Test
    fun `a target is set and removed`() {
        val start = arrayOf("validFrom" to "2026-11-30")
        send("TargetChanged", "target-changed", *start, "revision" to 1L, "nutrients" to mapOf("energyKcal" to "861.5"))
        send("TargetChanged", "target-changed", *start, "revision" to 2L, "nutrients" to null)

        verify { nutrition.target(gym, ana, Target(monday, 1, energy)) }
        verify { nutrition.target(gym, ana, Target(monday, 2, null)) }
    }

    @Test
    fun `an event nobody can use goes aside without its content`() {
        shouldThrow<MalformedEventException> { sendDay("many") }.stackTraceToString() shouldNotContain "many"
        shouldThrow<MalformedEventException> { sendDay("-1") }

        sendDay(type = "SomethingNew")
        confirmVerified(nutrition)
    }
}
