package io.github.adrianrevilla009.vivara.training.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.util.UUID

/** Write exercises and programs, give them to people, and publish the workout of the day. */
val TRAINING_MANAGE = Permission("training:manage")

/** The text about health data people must have agreed to. Raise it with `Purpose.HEALTH_DATA` of identity. */
const val CONSENT_VERSION = 1

/** Why a request was refused; expected outcomes, not errors. */
enum class Refusal {
    NOT_ALLOWED,
    NOT_FOUND,
    KEY_REUSED,
    NO_CONSENT,
    TOO_MANY,

    /** Names an exercise that does not exist or is no longer offered. */
    UNKNOWN_EXERCISE,

    /** A set does not say what counts in its exercise. */
    INCOMPLETE_SET,

    /** A day that has not come yet. */
    IN_THE_FUTURE,

    /** Staff name somebody who has left the tenant. */
    NOT_A_MEMBER,

    /** The times of a race do not fit its parts, or the score is missing. */
    WRONG_SCORE,

    /** Whoever wants to be seen needs a name. */
    NO_NAME,

    /** Not a figure that a body can have. */
    WRONG_FIGURE,

    /** Not a file of health data we know, or a broken one. */
    UNREADABLE_FILE,
}

internal fun refused(reason: Refusal): Outcome<Refusal, Nothing> = Outcome.failure(reason)

/** Training is for people; a token of a service never gets here. */
internal val RequestContext.person: ActorId
    get() = checkNotNull((actor as? Actor.User)?.id) { "Only people train" }

internal fun <T> RequestContext.ifStaff(then: () -> Outcome<Refusal, T>): Outcome<Refusal, T> =
    if (TRAINING_MANAGE in permissions) then() else refused(Refusal.NOT_ALLOWED)

/** In the place of an id that a command is about to make. */
internal val NO_ID = UUID(0, 0)
