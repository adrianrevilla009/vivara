package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import com.stripe.param.AccountCreateParams
import com.stripe.param.AccountCreateParams.Controller
import com.stripe.param.AccountLinkCreateParams
import io.github.adrianrevilla009.vivara.billing.application.Account
import io.github.adrianrevilla009.vivara.billing.application.PayoutAccounts
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.stereotype.Component
import java.net.URI

/**
 * Accounts of tenants (Stripe Connect). Each tenant deals with Stripe itself: Stripe checks
 * who it is, takes its fees from it and bears the losses, so the platform never holds money.
 */
@Component
class StripeAccounts(
    private val stripe: Stripe,
    private val properties: StripeProperties,
) : PayoutAccounts {
    override fun open(tenant: TenantId): Account {
        val controller =
            Controller
                .builder()
                .setFees(
                    Controller.Fees
                        .builder()
                        .setPayer(Controller.Fees.Payer.ACCOUNT)
                        .build(),
                ).setLosses(
                    Controller.Losses
                        .builder()
                        .setPayments(Controller.Losses.Payments.STRIPE)
                        .build(),
                ).setRequirementCollection(Controller.RequirementCollection.STRIPE)
                .setStripeDashboard(
                    Controller.StripeDashboard
                        .builder()
                        .setType(Controller.StripeDashboard.Type.FULL)
                        .build(),
                ).build()
        val params =
            AccountCreateParams
                .builder()
                .setController(controller)
                .putMetadata(Marks.TENANT, "$tenant")
                .build()
        // Two people who begin at once get the same account.
        val account = stripe.ask(key = "account:$tenant") { accounts().create(params, it) }
        return Account(AccountRef(account.id), account.chargesEnabled == true)
    }

    override fun onboarding(account: AccountRef): URI {
        val params =
            AccountLinkCreateParams
                .builder()
                .setAccount(account.value)
                .setType(AccountLinkCreateParams.Type.ACCOUNT_ONBOARDING)
                .setRefreshUrl("${properties.appUrl}/billing?account=again")
                .setReturnUrl("${properties.appUrl}/billing?account=done")
                .build()
        return URI(stripe.ask { accountLinks().create(params, it) }.url)
    }

    override fun read(account: AccountRef): Account =
        Account(account, stripe.ask { accounts().retrieve(account.value, it) }.chargesEnabled == true)
}
