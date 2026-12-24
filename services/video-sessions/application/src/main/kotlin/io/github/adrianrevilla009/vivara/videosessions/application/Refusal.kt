package io.github.adrianrevilla009.vivara.videosessions.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.mapError
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentRefusal

/** Offer appointments and hold them. */
val APPOINTMENTS_MANAGE = Permission("appointments:manage")

/** The text about health data people must have agreed to. Raise it with `Purpose.HEALTH_DATA` of identity. */
const val CONSENT_VERSION = 1

/** Why a request was refused; expected outcomes, not errors. */
enum class Refusal {
    NOT_ALLOWED,
    NOT_FOUND,
    KEY_REUSED,

    /** Somebody was faster, or it was never free. */
    SLOT_TAKEN,
    TOO_MANY,

    /** Staff name somebody who left the tenant, or themselves. */
    NOT_A_MEMBER,

    /** Not within the next weeks. */
    WRONG_TIME,
    TOO_EARLY,
    TOO_LATE,
    WRONG_STATE,
    NO_CONSENT,

    /** Not one answer for each question. */
    WRONG_ANSWERS,

    /** The video server does not answer. */
    ROOMS_AWAY,
}

internal fun refused(reason: Refusal): Outcome<Refusal, Nothing> = Outcome.failure(reason)

internal fun <T> Outcome<AppointmentRefusal, T>.asRefusal(): Outcome<Refusal, T> =
    mapError {
        when (it) {
            AppointmentRefusal.TOO_EARLY -> Refusal.TOO_EARLY
            AppointmentRefusal.TOO_LATE -> Refusal.TOO_LATE
            AppointmentRefusal.WRONG_STATE -> Refusal.WRONG_STATE
        }
    }

/** Appointments are for people; a token of a service never gets here. */
internal val RequestContext.person: ActorId
    get() = checkNotNull((actor as? Actor.User)?.id) { "Only people meet" }

/** Whether the person who asks has left, or is the professional of [appointment] without having the role any more. */
internal fun Members.refuse(
    context: RequestContext,
    appointment: Appointment,
): Boolean {
    val me = context.person
    val isProfessional = APPOINTMENTS_MANAGE in context.permissions && !offersNoMore(me)
    return hasLeft(me) || (me == appointment.professional.id && !isProfessional)
}

internal fun <T> RequestContext.ifMay(
    permission: Permission,
    then: () -> Outcome<Refusal, T>,
): Outcome<Refusal, T> = if (permission in permissions) then() else refused(Refusal.NOT_ALLOWED)
