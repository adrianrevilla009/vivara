package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.security.SignedInPerson
import io.github.adrianrevilla009.vivara.tenant.application.JoinTenant
import io.github.adrianrevilla009.vivara.tenant.application.ManageInvitations
import io.github.adrianrevilla009.vivara.tenant.application.Person
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationId
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationToken
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.time.Instant
import java.util.UUID

data class InvitationResponse(
    val id: UUID,
    val email: String,
    val role: String,
    val expiresAt: Instant,
)

data class InvitationsResponse(
    val items: List<InvitationResponse>,
    val next: String?,
)

data class InviteRequest(
    val email: String?,
    val role: String?,
)

data class AcceptRequest(
    val token: String?,
)

data class JoinedResponse(
    val tenantId: UUID,
    val tenantName: String,
    val role: String,
)

data class CreatedResponse(
    val id: UUID,
)

private fun Invitation.toEntry() = InvitationResponse(id.value, email.value, role.name, expiresAt)

/** Implements the invitation operations of `contracts/openapi/tenant/v1.yaml`. */
@RestController
class InvitationController(
    private val manage: ManageInvitations,
    private val join: JoinTenant,
) {
    @GetMapping("/v1/invitations")
    fun invitations(
        context: RequestContext,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(required = false) limit: Int?,
    ): InvitationsResponse {
        val after = cursor?.let { parsed("cursor") { InvitationId.parse(it) } }
        val page = manage.openInvitations(context, after, pageSize(limit)).orRefuse()
        return InvitationsResponse(page.items.map { it.toEntry() }, page.next?.value)
    }

    @PostMapping("/v1/invitations")
    fun invite(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: InviteRequest,
    ): ResponseEntity<CreatedResponse> {
        val attempt = parsed("Idempotency-Key") { IdempotencyKey(key) }
        val email = field("/email", EmailAddress.of(request.email.orEmpty()))
        val role = field("/role", enumOf<Role>(request.role))
        val id = manage.invite(context, attempt, email, role).orRefuse().value
        return ResponseEntity.created(URI("/v1/invitations/$id")).body(CreatedResponse(id))
    }

    @DeleteMapping("/v1/invitations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun revoke(
        context: RequestContext,
        @PathVariable id: String,
    ) {
        manage.revoke(context, parsed("id") { InvitationId.parse(id) }).orRefuse()
    }

    /** Works without an active tenant: the person may not belong to any yet. */
    @PostMapping("/v1/invitations/accept")
    fun accept(
        person: SignedInPerson,
        @RequestBody request: AcceptRequest,
    ): JoinedResponse {
        val token = InvitationToken.parse(request.token.orEmpty()) ?: refuse(Refusal.INVITATION_INVALID)
        val joined = join.accept(person.toPerson(), token).orRefuse()
        return JoinedResponse(joined.tenant.id.value, joined.tenant.name.value, joined.member.role.name)
    }
}

private fun SignedInPerson.toPerson() =
    Person(id, email?.takeIf { emailVerified }?.let(EmailAddress::of), name?.takeIf { it.isNotBlank() })
