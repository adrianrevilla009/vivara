package io.github.adrianrevilla009.vivara.audit.adapters.inbound

import io.github.adrianrevilla009.vivara.audit.application.AuditLog
import io.github.adrianrevilla009.vivara.audit.domain.AuditEntry
import io.github.adrianrevilla009.vivara.audit.domain.EntryId
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.security.require
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

data class EntryResponse(
    val id: UUID,
    val occurredAt: Instant,
    val category: String,
    val actor: Reference,
    val action: String,
    val target: Reference,
    val details: Map<String, String>,
)

data class Reference(
    val type: String,
    val id: String,
)

data class EntryPageResponse(
    val items: List<EntryResponse>,
    val next: String?,
)

private fun AuditEntry.toResponse() =
    EntryResponse(
        id = id.value,
        occurredAt = occurredAt,
        category = category.name,
        actor = Reference(actor.type.name, actor.id),
        action = action,
        target = Reference(target.type, target.id),
        details = details,
    )

private fun Page<AuditEntry>.toPage() = EntryPageResponse(items.map { it.toResponse() }, next?.value)

/** Implements `contracts/openapi/audit/v1.yaml`. */
@RestController
class AuditController(
    private val log: AuditLog,
) {
    @GetMapping("/v1/entries")
    fun entries(
        context: RequestContext,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(required = false) limit: Int?,
    ): EntryPageResponse {
        context.require(READ)
        return log.read(context.tenantId, entryId(cursor), size(limit)).toPage()
    }

    /** Without a tenant: what belongs to none, such as the operators' own lists. */
    @GetMapping("/v1/root/entries")
    fun entriesOf(
        operator: Actor.Operator,
        @RequestParam(required = false) tenant: String?,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(required = false) limit: Int?,
    ): EntryPageResponse {
        val whose = tenant?.let { parsed("tenant") { TenantId.parse(it) } } ?: TenantId.PLATFORM
        return log.readAsOperator(operator, whose, entryId(cursor), size(limit)).toPage()
    }

    private fun entryId(cursor: String?) = cursor?.let { parsed("cursor") { EntryId.parse(it) } }

    private fun size(limit: Int?) = limit?.let { parsed("limit") { PageSize(it) } } ?: PageSize.DEFAULT

    private fun <T> parsed(
        parameter: String,
        parse: () -> T,
    ): T =
        try {
            parse()
        } catch (failure: IllegalArgumentException) {
            throw PlatformException(PlatformErrors.INVALID_REQUEST, "'$parameter' is not valid.", cause = failure)
        }

    private companion object {
        val READ = Permission("audit:read")
    }
}
