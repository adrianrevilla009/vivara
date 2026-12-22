package io.github.adrianrevilla009.vivara.audit.application

import io.github.adrianrevilla009.vivara.audit.domain.ActorType
import io.github.adrianrevilla009.vivara.audit.domain.AuditEntry
import io.github.adrianrevilla009.vivara.audit.domain.Category
import io.github.adrianrevilla009.vivara.audit.domain.EntryId
import io.github.adrianrevilla009.vivara.audit.domain.RecordedActor
import io.github.adrianrevilla009.vivara.audit.domain.Target
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.temporal.ChronoUnit

/** Runs work in one transaction that sees one tenant's entries. */
interface TenantWork {
    fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T
}

/** Append only. */
interface Entries {
    /** Stores [entry]; one with a known id is ignored. */
    fun append(entry: AuditEntry)

    /** Newest first, starting below [after]. */
    fun newest(
        after: EntryId?,
        limit: PageSize,
    ): List<AuditEntry>
}

class AuditLog(
    private val work: TenantWork,
    private val entries: Entries,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun append(entry: AuditEntry) = work.run(entry.tenantId) { entries.append(entry) }

    /** For the tenant's own people; the caller has checked their permission. */
    fun read(
        tenant: TenantId,
        after: EntryId?,
        size: PageSize,
    ): Page<AuditEntry> = work.run(tenant) { page(after, size) }

    /** An operator's look at a tenant's trail leaves an entry in that trail. */
    fun readAsOperator(
        operator: Actor.Operator,
        tenant: TenantId,
        after: EntryId?,
        size: PageSize,
    ): Page<AuditEntry> =
        work.run(tenant) {
            page(after, size).also { entries.append(lookedAt(operator, tenant)) }
        }

    private fun page(
        after: EntryId?,
        size: PageSize,
    ): Page<AuditEntry> {
        val found = entries.newest(after, size)
        val last = found.lastOrNull()?.takeIf { found.size == size.value }
        return Page(found, last?.let { Cursor(it.id.toString()) })
    }

    private fun lookedAt(
        operator: Actor.Operator,
        tenant: TenantId,
    ) = AuditEntry(
        id = EntryId(ids.next()),
        tenantId = tenant,
        category = Category.ACCESS,
        actor = RecordedActor(ActorType.OPERATOR, operator.id.toString()),
        action = "audit.read",
        target = Target("tenant", tenant.toString()),
        details = emptyMap(),
        occurredAt = time.now().truncatedTo(ChronoUnit.MILLIS),
    )
}
