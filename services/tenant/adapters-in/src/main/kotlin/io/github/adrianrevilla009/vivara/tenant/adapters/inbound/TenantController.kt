package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.security.OpenToKeys
import io.github.adrianrevilla009.vivara.tenant.application.ManageMembers
import io.github.adrianrevilla009.vivara.tenant.application.MemberFilter
import io.github.adrianrevilla009.vivara.tenant.application.Overview
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.MemberId
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

data class OverviewResponse(
    val id: UUID,
    val name: String,
    val type: String,
    val plan: String,
    val timeZone: String,
    val locale: String,
    val me: MeResponse,
    val staff: UsageResponse,
    val clients: UsageResponse,
)

data class MeResponse(
    val memberId: UUID,
    val role: String,
    val permissions: List<String>,
)

data class UsageResponse(
    val used: Int,
    val limit: Int?,
)

data class MemberResponse(
    val id: UUID,
    val personId: UUID,
    val name: String?,
    val email: String,
    val role: String,
    val joinedAt: Instant,
)

data class MemberPageResponse(
    val items: List<MemberResponse>,
    val next: String?,
)

data class RoleRequest(
    val role: String?,
)

private fun Overview.toResponse() =
    OverviewResponse(
        id = tenant.id.value,
        name = tenant.name.value,
        type = tenant.type.name,
        plan = tenant.plan.name,
        timeZone = tenant.timeZone.id,
        locale = tenant.language.tag,
        me = MeResponse(me.id.value, me.role.name, me.role.permissions.map { it.value }),
        staff = UsageResponse(usage.staff, tenant.plan.maxStaff),
        clients = UsageResponse(usage.clients, tenant.plan.maxClients),
    )

private fun Member.toEntry() = MemberResponse(id.value, person.value, name, email.value, role.name, joinedAt)

/** Implements the tenant and member operations of `contracts/openapi/tenant/v1.yaml`. */
@RestController
class TenantController(
    private val manage: ManageMembers,
) {
    @GetMapping("/v1/tenant")
    fun overview(context: RequestContext): OverviewResponse = manage.overview(context).orRefuse().toResponse()

    @OpenToKeys
    @GetMapping("/v1/members")
    fun members(
        context: RequestContext,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(required = false) limit: Int?,
        @RequestParam(required = false) q: String?,
        @RequestParam(required = false) person: List<String>?,
    ): MemberPageResponse {
        val after = cursor?.let { parsed("cursor") { MemberId.parse(it) } }
        val people = person?.let { ids -> parsed("person") { ids.map(ActorId::parse).toSet() } }
        val filter = parsed("q or person") { MemberFilter(q, people) }
        val page = manage.list(context, after, pageSize(limit), filter).orRefuse()
        return MemberPageResponse(page.items.map { it.toEntry() }, page.next?.value)
    }

    @PutMapping("/v1/members/{id}/role")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun changeRole(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: RoleRequest,
    ) {
        manage.changeRole(context, memberId(id), field("/role", enumOf<Role>(request.role))).orRefuse()
    }

    @DeleteMapping("/v1/members/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable id: String,
    ) {
        manage.remove(context, memberId(id)).orRefuse()
    }

    private fun memberId(id: String) = parsed("id") { MemberId.parse(id) }
}
