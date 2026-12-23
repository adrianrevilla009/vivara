package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId

/** The plan of the tenant, its account, what it sells and what it was paid. */
val BILLING_MANAGE = Permission("billing:manage")

/** See the credits of others and give them some. */
val CREDITS_MANAGE = Permission("credits:manage")

/** Why a request was refused; expected outcomes, not errors. */
enum class Refusal {
    NOT_ALLOWED,
    NOT_FOUND,
    KEY_REUSED,
    LIMIT_REACHED,

    /** The tenant has no account with the payment provider that takes money. */
    CANNOT_SELL,

    /** The product is not sold any more. */
    ARCHIVED,

    /** The person has this membership already. */
    ALREADY_MEMBER,

    /** The tenant has this plan already, or has none that could end. */
    SAME_PLAN,
    NOT_REFUNDABLE,

    /** The payment provider does not answer. */
    PROVIDER_AWAY,
}

internal fun refused(reason: Refusal): Outcome<Refusal, Nothing> = Outcome.failure(reason)

/** Money is for people; a token of a service never gets here. */
internal val RequestContext.person: ActorId
    get() = checkNotNull((actor as? Actor.User)?.id) { "Only people buy" }

internal fun <T> RequestContext.ifMay(
    permission: Permission,
    then: () -> Outcome<Refusal, T>,
): Outcome<Refusal, T> = if (permission in permissions) then() else refused(Refusal.NOT_ALLOWED)
