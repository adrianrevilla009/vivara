package io.github.adrianrevilla009.vivara.billing.adapters.inbound

import io.github.adrianrevilla009.vivara.billing.application.Credits
import io.github.adrianrevilla009.vivara.billing.application.KeepCredits
import io.github.adrianrevilla009.vivara.billing.domain.Invoice
import io.github.adrianrevilla009.vivara.billing.domain.Membership
import io.github.adrianrevilla009.vivara.billing.domain.Offer
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.security.OpenToKeys
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

data class LotBody(
    val left: Int,
    val expiresAt: Instant?,
)

data class LineBody(
    val kind: String,
    val credits: Int,
    val at: Instant,
)

data class CreditsBody(
    val balance: Int,
    val unlimited: Boolean,
    val lots: List<LotBody>,
    val lines: List<LineBody>,
)

data class GiveRequest(
    val credits: Int?,
    val validDays: Int?,
)

data class MembershipBody(
    val id: UUID,
    val name: String,
    val monthlyCredits: Int?,
    val status: String,
    val ending: Boolean,
    val periodEnd: Instant?,
)

data class InvoiceBody(
    val number: String?,
    val cents: Long,
    val status: String,
    val issuedAt: Instant,
    val page: String?,
    val pdf: String?,
)

/** A list that is not paged. */
data class ListBody<T>(
    val items: List<T>,
)

internal fun Credits.toBody() =
    CreditsBody(
        balance,
        unlimited,
        lots.map { LotBody(it.left, it.expiresAt) },
        lines.map { LineBody(it.entry.kind.name, it.entry.credits, it.at) },
    )

internal fun Membership.toBody() =
    MembershipBody(
        purchase.value,
        name.value,
        monthlyCredits,
        subscription.status.name,
        subscription.ending,
        subscription.periodEnd,
    )

internal fun Invoice.toBody() = InvoiceBody(number, amount.cents, status.name, issuedAt, page, pdf)

/** Implements `contracts/openapi/billing/v1.yaml`: what people have to spend and what they paid. */
@RestController
@RequestMapping("/v1")
class CreditsController(
    private val keep: KeepCredits,
) {
    @GetMapping("/me/credits")
    fun mine(context: RequestContext): CreditsBody = keep.mine(context).toBody()

    @GetMapping("/me/memberships")
    fun memberships(context: RequestContext) = ListBody(keep.memberships(context).map { it.toBody() })

    @DeleteMapping("/me/memberships/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun end(
        context: RequestContext,
        @PathVariable id: UUID,
    ) = keep.end(context, PurchaseId(id)).orRefuse()

    @GetMapping("/me/invoices")
    fun invoices(context: RequestContext) = ListBody(keep.invoices(context).map { it.toBody() })

    @OpenToKeys
    @GetMapping("/people/{id}/credits")
    fun of(
        context: RequestContext,
        @PathVariable id: UUID,
    ): CreditsBody = keep.of(context, ActorId(id)).orRefuse().toBody()

    @OpenToKeys
    @PostMapping("/people/{id}/credits")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun give(
        context: RequestContext,
        @PathVariable id: UUID,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: GiveRequest,
    ) {
        val credits = request.credits.field("/credits") { it.takeIf(Offer.CREDITS::contains) }
        val days = request.validDays.field("/validDays") { it.takeIf(Offer.VALID_DAYS::contains) }
        keep.give(context, key(key), ActorId(id), credits, days).orRefuse()
    }
}
