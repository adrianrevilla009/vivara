package io.github.adrianrevilla009.vivara.chat.application

import io.github.adrianrevilla009.vivara.chat.domain.ConversationRefusal
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.mapError

/** Only staff have it: whoever sees the members may write to all of them. */
val MEMBERS_READ = Permission("members:read")

/** Decide about reported messages. */
val CHAT_MODERATE = Permission("chat:moderate")

/** Why a request was refused; expected outcomes, not errors. */
enum class Refusal {
    NOT_ALLOWED,
    NOT_FOUND,
    KEY_REUSED,

    /** Nobody else of the tenant, as far as this service knows. */
    NOT_A_MEMBER,
    NO_NAME,
    NOT_A_GROUP,
    FULL,
    NOBODY_THERE,
    TOO_FAST,
    TOO_MANY_REPORTS,

    /** Somebody else has decided, and not the same. */
    ALREADY_DECIDED,
}

internal fun refused(reason: Refusal): Outcome<Refusal, Nothing> = Outcome.failure(reason)

internal fun <T> Outcome<ConversationRefusal, T>.asRefusal(): Outcome<Refusal, T> =
    mapError {
        when (it) {
            ConversationRefusal.NOT_A_GROUP -> Refusal.NOT_A_GROUP
            ConversationRefusal.FULL -> Refusal.FULL
            ConversationRefusal.NOBODY_THERE -> Refusal.NOBODY_THERE
        }
    }

/** Messages are for people; a token of a service never gets here. */
val RequestContext.person: ActorId
    get() = checkNotNull((actor as? Actor.User)?.id) { "Only people write" }

/** What the token says. It can be older than what this service was told: see [People.mayNow]. */
internal val RequestContext.standing
    get() =
        when {
            CHAT_MODERATE in permissions -> Standing.MODERATOR
            MEMBERS_READ in permissions -> Standing.TEAM
            else -> Standing.CLIENT
        }

/** A token lives on for minutes after somebody left or lost their role, so the news counts as well. */
internal fun People.mayNow(
    context: RequestContext,
    needed: Standing,
): Boolean {
    val known = find(context.person)
    return context.standing >= needed && known?.here != false && (known?.standing ?: needed) >= needed
}

/** Call it inside of the transaction. */
internal fun <T> People.ifMayNow(
    context: RequestContext,
    needed: Standing,
    then: () -> Outcome<Refusal, T>,
): Outcome<Refusal, T> = if (mayNow(context, needed)) then() else refused(Refusal.NOT_ALLOWED)
