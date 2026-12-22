package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.tenant.application.CreateTenant
import io.github.adrianrevilla009.vivara.tenant.application.OperateTenants
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Language
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.TenantName
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.TenantType
import io.github.adrianrevilla009.vivara.tenant.domain.timeZoneOf
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.time.Instant
import java.util.UUID

data class CreateTenantRequest(
    val name: String?,
    val type: String?,
    val plan: String?,
    val timeZone: String?,
    val locale: String?,
    val adminEmail: String?,
)

data class StatusRequest(
    val status: String?,
)

data class PlanRequest(
    val plan: String?,
)

data class AdminRequest(
    val email: String?,
)

data class TenantResponse(
    val id: UUID,
    val name: String,
    val type: String,
    val plan: String,
    val status: String,
    val timeZone: String,
    val locale: String,
    val createdAt: Instant,
)

data class TenantPageResponse(
    val items: List<TenantResponse>,
    val next: String?,
)

private fun Tenant.toEntry() =
    TenantResponse(id.value, name.value, type.name, plan.name, status.name, timeZone.id, language.tag, createdAt)

/** Operators only, see `platform-security`. Implements the root operations of the contract. */
@RestController
@RequestMapping("/v1/root/tenants")
class RootTenantController(
    private val tenants: OperateTenants,
) {
    @GetMapping
    fun list(
        operator: Actor.Operator,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(required = false) limit: Int?,
    ): TenantPageResponse {
        val after = cursor?.let { parsed("cursor") { TenantId.parse(it) } }
        val page = tenants.list(operator, after, pageSize(limit))
        return TenantPageResponse(page.items.map { it.toEntry() }, page.next?.value)
    }

    @PostMapping
    fun create(
        operator: Actor.Operator,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: CreateTenantRequest,
    ): ResponseEntity<CreatedResponse> {
        val command =
            CreateTenant(
                key = parsed("Idempotency-Key") { IdempotencyKey(key) },
                name = field("/name", TenantName.of(request.name.orEmpty())),
                type = field("/type", enumOf<TenantType>(request.type)),
                plan = field("/plan", enumOf<Plan>(request.plan)),
                timeZone = field("/timeZone", timeZoneOf(request.timeZone.orEmpty())),
                language = field("/locale", Language.of(request.locale.orEmpty())),
                adminEmail = field("/adminEmail", EmailAddress.of(request.adminEmail.orEmpty())),
            )
        val id = tenants.create(operator, command).orRefuse().value
        return ResponseEntity.created(URI("/v1/root/tenants/$id")).body(CreatedResponse(id))
    }

    @PutMapping("/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun changeStatus(
        operator: Actor.Operator,
        @PathVariable id: String,
        @RequestBody request: StatusRequest,
    ) {
        tenants.changeStatus(operator, tenantId(id), field("/status", enumOf<TenantStatus>(request.status))).orRefuse()
    }

    @PutMapping("/{id}/plan")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun changePlan(
        operator: Actor.Operator,
        @PathVariable id: String,
        @RequestBody request: PlanRequest,
    ) {
        tenants.changePlan(operator, tenantId(id), field("/plan", enumOf<Plan>(request.plan))).orRefuse()
    }

    @PostMapping("/{id}/admin-invitations")
    fun inviteAdmin(
        operator: Actor.Operator,
        @PathVariable id: String,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: AdminRequest,
    ): ResponseEntity<CreatedResponse> {
        val attempt = parsed("Idempotency-Key") { IdempotencyKey(key) }
        val email = field("/email", EmailAddress.of(request.email.orEmpty()))
        val invitation = tenants.inviteAdmin(operator, tenantId(id), attempt, email).orRefuse()
        return ResponseEntity.status(HttpStatus.CREATED).body(CreatedResponse(invitation.value))
    }

    private fun tenantId(id: String) = parsed("id") { TenantId.parse(id) }
}
