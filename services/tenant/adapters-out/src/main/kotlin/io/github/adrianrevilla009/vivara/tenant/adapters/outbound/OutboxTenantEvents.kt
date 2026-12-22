package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.tenant.application.MemberChange
import io.github.adrianrevilla009.vivara.tenant.application.TenantEvents
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import org.apache.avro.generic.GenericRecordBuilder
import org.springframework.stereotype.Component

/** Tenant events are keyed by tenant and membership events by person, so each stays in order. */
@Component
class OutboxTenantEvents(
    private val outbox: Outbox,
) : TenantEvents {
    private val time = TimeSource.system()
    private val created = AvroEventCodec.load("events/tenant-created/v1")
    private val statusChanged = AvroEventCodec.load("events/tenant-status-changed/v1")
    private val entitlementsChanged = AvroEventCodec.load("events/entitlements-changed/v1")
    private val membershipChanged = AvroEventCodec.load("events/membership-changed/v1")

    override fun created(tenant: Tenant) =
        publish(
            created,
            tenant.id,
            "name" to tenant.name.value,
            "type" to tenant.type.name,
            "plan" to tenant.plan.name,
            "timeZone" to tenant.timeZone.id,
            "locale" to tenant.language.tag,
        )

    override fun statusChanged(tenant: Tenant) = publish(statusChanged, tenant.id, "status" to tenant.status.name)

    override fun entitlementsChanged(tenant: Tenant) =
        publish(
            entitlementsChanged,
            tenant.id,
            "plan" to tenant.plan.name,
            "maxStaff" to tenant.plan.maxStaff,
            "maxClients" to tenant.plan.maxClients,
        )

    override fun memberChanged(
        member: Member,
        change: MemberChange,
    ) = publish(
        membershipChanged,
        member.tenantId,
        "memberId" to member.id.toString(),
        "personId" to member.person.toString(),
        "change" to change.name,
        "role" to member.role.name,
        stream = "tenant.membership.v1",
        key = member.person.toString(),
    )

    private fun publish(
        codec: AvroEventCodec,
        tenant: TenantId,
        vararg fields: Pair<String, Any?>,
        stream: String = "tenant.tenant.v1",
        key: String = tenant.toString(),
    ) {
        val payload = GenericRecordBuilder(codec.schema).set("occurredAt", time.now().toEpochMilli())
        fields.forEach { (name, value) -> payload.set(name, value) }
        val bytes = codec.encode(payload.build())
        outbox.append(OutboxEvent(UuidV7.generate(), tenant, stream, key, codec.schema.name, bytes))
    }
}
