package io.github.adrianrevilla009.vivara.videosessions.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.FreeText
import io.github.adrianrevilla009.vivara.videosessions.domain.Question
import java.time.Instant

/** What clients answer before a session and professionals write after it. All of it is health data of the client. */
@Suppress("LongParameterList") // the ports of the use case
class KeepNotes(
    private val work: Work,
    private val appointments: Appointments,
    private val notes: Notes,
    private val consents: Consents,
    private val members: Members,
    private val access: AccessLog,
) {
    fun answers(
        context: RequestContext,
        id: AppointmentId,
    ): Outcome<Refusal, List<Pair<Question, FreeText>>> =
        reading(context, id, "answers") { appointment ->
            val given = notes.answers(id)
            appointment.questions.mapIndexed { index, question ->
                question to (given.getOrNull(index) ?: FreeText.EMPTY)
            }
        }

    fun answer(
        context: RequestContext,
        id: AppointmentId,
        answers: List<FreeText>,
    ): Outcome<Refusal, Unit> =
        writing(context, id, { it.client.id }) {
            when {
                it.isOver -> refused(Refusal.WRONG_STATE)
                answers.size != it.questions.size -> refused(Refusal.WRONG_ANSWERS)
                else -> Outcome.success(notes.answer(it, answers))
            }
        }

    fun note(
        context: RequestContext,
        id: AppointmentId,
    ): Outcome<Refusal, FreeText> =
        reading(context, id, "note") {
            if (it.professional.id == context.person) notes.note(id) ?: FreeText.EMPTY else null
        }

    fun write(
        context: RequestContext,
        id: AppointmentId,
        note: FreeText,
    ): Outcome<Refusal, Unit> = writing(context, id, { it.professional.id }) { Outcome.success(notes.write(it, note)) }

    fun summary(
        context: RequestContext,
        id: AppointmentId,
    ): Outcome<Refusal, Summary> =
        reading(context, id, "summary") {
            // For the client the store finds it only when it is shared.
            notes.summary(id) ?: Summary(FreeText.EMPTY, shared = false).takeIf { _ ->
                it.professional.id == context.person
            }
        }

    fun write(
        context: RequestContext,
        id: AppointmentId,
        summary: Summary,
    ): Outcome<Refusal, Unit> =
        writing(context, id, { it.professional.id }) { Outcome.success(notes.write(it, summary)) }

    /** [find] says null when there is nothing for this person. */
    private fun <T : Any> reading(
        context: RequestContext,
        id: AppointmentId,
        what: String,
        find: (Appointment) -> T?,
    ): Outcome<Refusal, T> =
        work.run(context.tenantId, context.person) {
            val appointment = appointments.find(id)?.takeIf { it.concerns(context.person) }
            val found = appointment?.let(find)
            if (appointment == null || found == null) {
                refused(Refusal.NOT_FOUND)
            } else if (members.refuse(context, appointment)) {
                refused(Refusal.NOT_ALLOWED)
            } else {
                if (appointment.professional.id == context.person) {
                    access.read(context.tenantId, context.actor, what, id, appointment.client.id)
                }
                Outcome.success(found)
            }
        }

    private fun writing(
        context: RequestContext,
        id: AppointmentId,
        author: (Appointment) -> ActorId,
        write: (Appointment) -> Outcome<Refusal, Unit>,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId, context.person) {
            val appointment = appointments.find(id)?.takeIf { author(it) == context.person }
            when {
                appointment == null -> refused(Refusal.NOT_FOUND)
                members.refuse(context, appointment) -> refused(Refusal.NOT_ALLOWED)
                (consents.agreedTo(appointment.client.id) ?: 0) < CONSENT_VERSION -> refused(Refusal.NO_CONSENT)
                else -> write(appointment)
            }
        }

    /** Without the consent nothing more is written. What was written stays readable for its people. */
    fun consent(
        person: ActorId,
        version: Int?,
        at: Instant,
    ) = work.asPerson(person) { consents.record(person, version, at) }
}
