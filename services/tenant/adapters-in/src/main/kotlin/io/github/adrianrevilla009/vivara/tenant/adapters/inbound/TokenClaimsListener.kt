package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import io.github.adrianrevilla009.vivara.tenant.application.ActiveTenant
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * Brings tokens in step after somebody else changed a membership or a tenant.
 * It reads the tables, not the event, so repeated and late events do no harm.
 */
@Component
class TokenClaimsListener(
    private val active: ActiveTenant,
) {
    private val membershipChanged = AvroEventCodec.load("events/membership-changed/v1")

    @KafkaListener(topics = [MEMBERSHIPS, TENANTS], groupId = "tenant-token-claims")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        waitingForKeycloak {
            when (envelope.type) {
                "MembershipChanged" -> {
                    val person = membershipChanged.decode(envelope.payload).get("personId").toString()
                    active.refresh(personId(person), envelope.tenantId)
                }

                // After a reactivation people choose the tenant again.
                "TenantStatusChanged" -> {
                    active.leave(envelope.tenantId)
                }
            }
        }
    }

    private fun personId(text: String) =
        try {
            ActorId.parse(text)
        } catch (failure: IllegalArgumentException) {
            throw MalformedEventException("The event names no person", failure)
        }

    /** The error handler retries for as long as a store is down; for this event Keycloak is one. */
    private fun waitingForKeycloak(work: () -> Unit) =
        try {
            work()
        } catch (failure: PlatformException) {
            if (failure.code != PlatformErrors.UNAVAILABLE) throw failure
            throw DataAccessResourceFailureException("Tokens cannot be brought in step now", failure)
        }

    companion object {
        const val MEMBERSHIPS = "vivara.tenant.membership.v1"
        const val TENANTS = "vivara.tenant.tenant.v1"
    }
}
