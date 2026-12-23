package io.github.adrianrevilla009.vivara.billing.adapters.inbound

import io.github.adrianrevilla009.vivara.billing.application.CheckBooks
import io.github.adrianrevilla009.vivara.billing.application.PlanView
import io.github.adrianrevilla009.vivara.billing.application.RunAccount
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

data class AccountBody(
    val state: String,
)

data class PlanPrice(
    val name: String,
    val cents: Long,
)

data class PlanBody(
    val plan: String,
    val status: String?,
    val ending: Boolean,
    val periodEnd: Instant?,
    val plans: List<PlanPrice>,
    val invoices: List<InvoiceBody>,
)

data class PlanRequest(
    val plan: String?,
)

data class PurchaseBody(
    val id: UUID,
    val personId: UUID,
    val name: String,
    val cents: Long,
    val offer: OfferBody,
    val at: Instant,
    val state: String,
    val refundable: Boolean,
)

data class PurchasePage(
    val items: List<PurchaseBody>,
    val next: UUID?,
)

data class PeriodRequest(
    val from: String?,
    val to: String?,
)

data class FindingBody(
    val invoice: String,
    val difference: String,
)

data class ReportBody(
    val invoices: Int,
    val cents: Long,
    val repaired: Int,
    val findings: List<FindingBody>,
)

internal fun PlanView.toBody() =
    PlanBody(
        plan = (plan?.inForce ?: Plan.STARTER).name,
        status = plan?.subscription?.status?.name,
        ending = plan?.subscription?.ending == true,
        periodEnd = plan?.subscription?.periodEnd,
        plans = Plan.entries.map { PlanPrice(it.name, it.price.cents) },
        invoices = invoices.map { it.toBody() },
    )

internal fun Purchase.toBody() =
    PurchaseBody(id.value, person.value, name.value, price.cents, offer.toBody(), at, state.name, isRefundable)

/** Implements `contracts/openapi/billing/v1.yaml`: how the tenant is paid and what it pays. */
@RestController
@RequestMapping("/v1")
class MoneyController(
    private val run: RunAccount,
    private val check: CheckBooks,
) {
    @GetMapping("/account")
    fun account(context: RequestContext): AccountBody {
        val account = run.account(context).orRefuse()
        return AccountBody(
            when (account?.takesMoney) {
                null -> "NONE"
                false -> "INCOMPLETE"
                true -> "READY"
            },
        )
    }

    @PostMapping("/account/onboarding")
    fun onboard(context: RequestContext) = PageBody("${run.onboard(context).orRefuse()}")

    @GetMapping("/plan")
    fun plan(context: RequestContext): PlanBody = run.plan(context).orRefuse().toBody()

    @PostMapping("/plan/changes")
    fun choose(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: PlanRequest,
    ): PageBody {
        val plan = request.plan.field("/plan", Plan::valueOf)
        return PageBody(run.choose(context, key(key), plan).orRefuse()?.toString())
    }

    @DeleteMapping("/plan")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun endPlan(context: RequestContext) = run.end(context).orRefuse()

    @GetMapping("/purchases")
    fun purchases(
        context: RequestContext,
        @RequestParam cursor: UUID?,
        @RequestParam(defaultValue = "50") limit: Int,
    ): PurchasePage {
        val size = parsed("limit") { limit.also { require(it in PAGE_SIZES) } }
        val page = check.purchases(context, cursor?.let(::PurchaseId), size).orRefuse()
        return PurchasePage(
            page.map { it.toBody() },
            page
                .lastOrNull()
                ?.takeIf { page.size == size }
                ?.id
                ?.value,
        )
    }

    @PostMapping("/purchases/{id}/refund")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun refund(
        context: RequestContext,
        @PathVariable id: UUID,
    ) = check.refund(context, PurchaseId(id)).orRefuse()

    @PostMapping("/reconciliations")
    fun reconcile(
        context: RequestContext,
        @RequestBody request: PeriodRequest,
    ): ReportBody {
        val from = request.from.field("/from") { OffsetDateTime.parse(it).toInstant() }
        val to = request.to.field("/to") { OffsetDateTime.parse(it).toInstant() }
        if (to <= from || Duration.between(from, to) > LONGEST) {
            throw violation("/to", "is not after the beginning, or more than ${LONGEST.toDays()} days later")
        }
        val report = check.reconcile(context, from, to).orRefuse()
        val findings = report.findings.map { FindingBody(it.invoice.value, it.difference.name) }
        return ReportBody(report.invoices, report.cents, report.repaired, findings)
    }

    private companion object {
        val PAGE_SIZES = 1..100
        val LONGEST: Duration = Duration.ofDays(92)
    }
}
