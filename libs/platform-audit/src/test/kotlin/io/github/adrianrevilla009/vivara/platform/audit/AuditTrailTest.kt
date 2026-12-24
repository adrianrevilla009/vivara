package io.github.adrianrevilla009.vivara.platform.audit

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.ServiceName
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.kotest.matchers.shouldBe
import org.apache.avro.Schema
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericRecord
import org.apache.avro.message.BinaryMessageDecoder
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.Instant

class AuditTrailTest {
    private val now = Instant.parse("2026-12-22T10:00:00Z")
    private val published = mutableListOf<AuditMessage>()
    private val trail = AuditTrail(TimeSource.fixed(now), published::add)
    private val tenant = TenantId.new()

    // The contract, not the library's copy of it.
    private val schema =
        Schema.Parser().parse(Path.of("../../contracts/events/audit/audit-recorded/v1/1.avsc").toFile())

    private fun decoded() =
        BinaryMessageDecoder<GenericRecord>(GenericData.get(), schema).decode(published.last().payload)

    private fun record(actor: Actor) =
        trail.record(AuditRecord(tenant, actor, "order.cancelled", "order", "o-1", mapOf("reason" to "late")))

    @Test
    fun `an entry says who did what to what and when`() {
        val user = ActorId.new()

        record(Actor.User(user))

        val message = published.single()
        listOf(message.stream, message.key, message.type) shouldBe listOf("audit.entry.v1", "o-1", "AuditRecorded")
        message.tenantId shouldBe tenant
        val entry = decoded()
        entry["category"].toString() shouldBe "CHANGE"
        entry["actorType"].toString() shouldBe "USER"
        entry["actorId"].toString() shouldBe "$user"
        entry["action"].toString() shouldBe "order.cancelled"
        entry["targetType"].toString() shouldBe "order"
        entry["details"].toString() shouldBe "{reason=late}"
        entry["occurredAt"] shouldBe now.toEpochMilli()
    }

    @Test
    fun `every kind of actor is recorded`() {
        val operator = ActorId.new()

        fun actorAfter(actor: Actor): String {
            record(actor)
            return decoded().let { "${it["actorType"]} ${it["actorId"]}" }
        }

        actorAfter(Actor.Operator(operator)) shouldBe "OPERATOR $operator"
        actorAfter(Actor.Service(ServiceName("billing"))) shouldBe "SERVICE billing"
        actorAfter(Actor.Key(operator)) shouldBe "SERVICE key $operator"
        actorAfter(Actor.System) shouldBe "SYSTEM system"
    }

    @Test
    fun `reading something sensitive is an access entry`() {
        trail.record(AuditRecord(tenant, Actor.System, "a.read", "a", "1", category = AuditCategory.ACCESS))

        decoded()["category"].toString() shouldBe "ACCESS"
    }
}
