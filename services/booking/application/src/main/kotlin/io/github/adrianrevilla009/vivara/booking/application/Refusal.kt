package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.RosterRefusal
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.mapError

/** Plan places, types and classes. */
val CLASSES_MANAGE = Permission("classes:manage")

/** See class lists, add people and check them in. */
val BOOKINGS_MANAGE = Permission("bookings:manage")

/** Why a request was refused; expected outcomes, not errors. */
enum class Refusal {
    NOT_ALLOWED,
    NOT_FOUND,
    KEY_REUSED,

    /** The request names a room that does not exist. */
    NO_SUCH_ROOM,
    NO_SUCH_TYPE,

    /** Staff name somebody who left the tenant. */
    NOT_A_MEMBER,

    /** The room or the instructor has another class then. */
    CLASH,
    DAY_CLOSED,
    LIMIT_REACHED,
    NOT_OPEN_YET,
    STARTED,
    CLASS_CANCELLED,
    ALREADY_BOOKED,
    FULL,
    TOO_MANY_BOOKINGS,

    /** Too many strikes. */
    BARRED,
    TOO_EARLY,
    ALREADY_THERE,
    WRONG_STATE,
}

internal fun refused(reason: Refusal): Outcome<Refusal, Nothing> = Outcome.failure(reason)

internal fun <T> Outcome<RosterRefusal, T>.asRefusal(): Outcome<Refusal, T> =
    mapError {
        when (it) {
            RosterRefusal.NOT_OPEN_YET -> Refusal.NOT_OPEN_YET
            RosterRefusal.STARTED -> Refusal.STARTED
            RosterRefusal.CANCELLED -> Refusal.CLASS_CANCELLED
            RosterRefusal.ALREADY_BOOKED -> Refusal.ALREADY_BOOKED
            RosterRefusal.FULL -> Refusal.FULL
            RosterRefusal.NO_SUCH_BOOKING -> Refusal.NOT_FOUND
            RosterRefusal.WRONG_STATE -> Refusal.WRONG_STATE
            RosterRefusal.TOO_EARLY -> Refusal.TOO_EARLY
            RosterRefusal.ALREADY_THERE -> Refusal.ALREADY_THERE
        }
    }

/** Who asks. A key has an id like a person has, but no booking or purchase is ever its own. */
internal val RequestContext.person: ActorId
    get() =
        when (val who = actor) {
            is Actor.User -> who.id
            is Actor.Key -> who.id
            else -> error("Only people book")
        }

internal fun <T> RequestContext.ifMay(
    permission: Permission,
    then: () -> Outcome<Refusal, T>,
): Outcome<Refusal, T> = if (permission in permissions) then() else refused(Refusal.NOT_ALLOWED)
