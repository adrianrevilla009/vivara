package io.github.adrianrevilla009.vivara.audit.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.time.Instant
import java.util.UUID

/** The id of the event that reported the entry, so a repeated event is recognized. */
@JvmInline
value class EntryId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): EntryId = EntryId(parseUuid(text))
    }
}

enum class Category { CHANGE, ACCESS }

enum class ActorType { USER, OPERATOR, SERVICE, SYSTEM }

/** Who acted: the id of a person, the name of a service, or `system`. */
data class RecordedActor(
    val type: ActorType,
    val id: String,
)

/** What was acted on, e.g. a `membership` and its id. */
data class Target(
    val type: String,
    val id: String,
)

/** One line of the trail. There is no way to change it: it states what happened. */
data class AuditEntry(
    val id: EntryId,
    val tenantId: TenantId,
    val category: Category,
    val actor: RecordedActor,
    val action: String,
    val target: Target,
    val details: Map<String, String>,
    val occurredAt: Instant,
) {
    init {
        require(action.isNotBlank() && target.type.isNotBlank() && target.id.isNotBlank() && actor.id.isNotBlank()) {
            "An audit entry says who did what to what"
        }
    }
}
