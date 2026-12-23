package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import com.stripe.StripeClient
import com.stripe.exception.StripeException
import com.stripe.net.RequestOptions
import com.stripe.service.V1Services
import io.github.adrianrevilla009.vivara.billing.application.ProviderFailure
import io.github.adrianrevilla009.vivara.billing.domain.AccountRef
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Component

@ConfigurationProperties("vivara.stripe")
data class StripeProperties(
    val apiKey: String,
    /** Signs what Stripe says about the platform, and about the accounts of tenants. */
    val platformSecret: String,
    val accountsSecret: String,
    /** Another address than Stripe's own, for the stand-in of local clusters and tests. */
    val apiBase: String = "https://api.stripe.com",
    /** The share of the platform of what tenants sell. */
    val feePercent: Int,
    /** Address of the web app, without a slash at the end. */
    val appUrl: String,
) {
    init {
        // Real money is a decision of its own (ADR 0013), not a matter of pasting another key.
        require("_live_" !in apiKey) { "This platform only takes keys of the test mode" }
        require(feePercent in 0..MOST_PERCENT) { "The fee is a share of the price" }
    }

    override fun toString() = "StripeProperties(apiBase=$apiBase, feePercent=$feePercent)"

    private companion object {
        const val MOST_PERCENT = 30
    }
}

/** Calls Stripe. Whatever goes wrong becomes a [ProviderFailure] without the details of the request. */
@Component
@EnableConfigurationProperties(StripeProperties::class)
class Stripe(
    properties: StripeProperties,
) {
    private val client =
        StripeClient
            .builder()
            .setApiKey(properties.apiKey)
            .setApiBase(properties.apiBase)
            .setConnectTimeout(CONNECT_MILLIS)
            .setReadTimeout(READ_MILLIS)
            // The library repeats a request with the same idempotency key.
            .setMaxNetworkRetries(RETRIES)
            .build()

    /** [account] is the tenant's account the call is about; null for the platform itself. */
    fun <T> ask(
        account: AccountRef? = null,
        key: String? = null,
        call: V1Services.(RequestOptions) -> T,
    ): T {
        val options = RequestOptions.builder().setStripeAccount(account?.value).setIdempotencyKey(key)
        return try {
            client.v1().call(options.build())
        } catch (failure: StripeException) {
            val status = failure.statusCode ?: 0
            // No answer at all, a conflict of two requests at once, too many of them, or trouble at Stripe.
            val isTemporary = status == 0 || status == CONFLICT || status == TOO_MANY || status >= SERVER_ERROR
            val message = "Stripe: $status ${failure.code} ${failure.requestId}"
            throw StripeRefusal(failure.code, message, failure, isTemporary)
        }
    }

    private companion object {
        const val CONNECT_MILLIS = 3_000
        const val READ_MILLIS = 15_000
        const val RETRIES = 2
        const val CONFLICT = 409
        const val TOO_MANY = 429
        const val SERVER_ERROR = 500
    }
}

/** [code] tells failures apart that mean something. */
class StripeRefusal(
    val code: String?,
    message: String,
    cause: Throwable,
    isTemporary: Boolean,
) : ProviderFailure(message, cause, isTemporary)

/** What we write on objects of Stripe, to know them again. */
internal object Marks {
    const val TENANT = "tenant"
    const val PURCHASE = "purchase"
    const val PLAN = "plan"
}
