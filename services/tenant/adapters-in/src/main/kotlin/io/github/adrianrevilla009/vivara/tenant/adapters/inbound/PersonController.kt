package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.security.SignedInPerson
import io.github.adrianrevilla009.vivara.tenant.application.ActiveTenant
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

data class MyTenantResponse(
    val id: UUID,
    val name: String,
    val type: String,
    val role: String,
)

data class MyTenantsResponse(
    val items: List<MyTenantResponse>,
)

data class ActiveTenantRequest(
    val tenantId: String?,
)

/** What a person does across their tenants; works without an active one. */
@RestController
class PersonController(
    private val active: ActiveTenant,
) {
    @GetMapping("/v1/me/tenants")
    fun tenants(person: SignedInPerson) =
        MyTenantsResponse(
            active.choices(person.id).map { (tenant, role) ->
                MyTenantResponse(tenant.id.value, tenant.name.value, tenant.type.name, role.name)
            },
        )

    @PutMapping("/v1/me/active-tenant")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun switch(
        person: SignedInPerson,
        @RequestBody request: ActiveTenantRequest,
    ) {
        active.switch(person.id, field("/tenantId", tenantIdOrNull(request.tenantId))).orRefuse()
    }

    private fun tenantIdOrNull(text: String?): TenantId? =
        try {
            text?.let(TenantId::parse)
        } catch (_: IllegalArgumentException) {
            null
        }
}
