package io.github.adrianrevilla009.vivara.videosessions.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

enum class Status {
    BOOKED,

    /** The professional is in and lets the client in. */
    OPEN,
    ENDED,
    CANCELLED,
}

enum class Change { BOOKED, CANCELLED, STARTED, ENDED }

enum class AppointmentRefusal { TOO_EARLY, TOO_LATE, WRONG_STATE }

/** Two people meet in a video room. What it says about the offer is a copy, so later changes do not touch it. */
data class Appointment(
    val id: AppointmentId,
    val professional: Person,
    val client: Person,
    val title: Label,
    val zone: ZoneId,
    val startsAt: Instant,
    val endsAt: Instant,
    val questions: List<Question>,
    val status: Status = Status.BOOKED,
    val revision: Long = 1,
) {
    init {
        require(professional.id != client.id) { "Nobody meets themselves" }
        require(startsAt < endsAt) { "It ends before it begins" }
    }

    /** From then on the professional can open the room. */
    val opensAt: Instant get() = startsAt - EARLY

    /** Then the room is closed, whoever is still talking. */
    val closesAt: Instant get() = endsAt + OVERTIME

    val isOver get() = status == Status.ENDED || status == Status.CANCELLED

    fun concerns(person: ActorId) = person == professional.id || person == client.id

    /** The same appointment when it is open already. */
    fun open(now: Instant): Outcome<AppointmentRefusal, Appointment> =
        when {
            status == Status.OPEN -> Outcome.success(this)
            status != Status.BOOKED -> Outcome.failure(AppointmentRefusal.WRONG_STATE)
            now < opensAt -> Outcome.failure(AppointmentRefusal.TOO_EARLY)
            now >= endsAt -> Outcome.failure(AppointmentRefusal.TOO_LATE)
            else -> Outcome.success(become(Status.OPEN))
        }

    /** The same appointment when it has ended already. */
    fun end(): Outcome<AppointmentRefusal, Appointment> =
        when (status) {
            Status.ENDED -> Outcome.success(this)
            Status.OPEN -> Outcome.success(become(Status.ENDED))
            else -> Outcome.failure(AppointmentRefusal.WRONG_STATE)
        }

    /** The same appointment when it is cancelled already. */
    fun cancel(now: Instant): Outcome<AppointmentRefusal, Appointment> =
        when {
            status == Status.CANCELLED -> Outcome.success(this)
            status != Status.BOOKED -> Outcome.failure(AppointmentRefusal.WRONG_STATE)
            now >= endsAt -> Outcome.failure(AppointmentRefusal.TOO_LATE)
            else -> Outcome.success(become(Status.CANCELLED))
        }

    /** Whether somebody gets in at [now]: false means the waiting room. */
    fun admits(now: Instant): Outcome<AppointmentRefusal, Boolean> =
        when {
            isOver -> Outcome.failure(AppointmentRefusal.WRONG_STATE)
            now < opensAt -> Outcome.failure(AppointmentRefusal.TOO_EARLY)
            now >= (if (status == Status.OPEN) closesAt else endsAt) -> Outcome.failure(AppointmentRefusal.TOO_LATE)
            else -> Outcome.success(status == Status.OPEN)
        }

    private fun become(next: Status) = copy(status = next, revision = revision + 1)

    companion object {
        val EARLY: Duration = Duration.ofMinutes(15)
        val OVERTIME: Duration = Duration.ofHours(1)
    }
}
