package io.github.adrianrevilla009.vivara.videosessions.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.security.SignedInPerson
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.Hours
import io.github.adrianrevilla009.vivara.videosessions.domain.Label
import io.github.adrianrevilla009.vivara.videosessions.domain.Offer
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import io.github.adrianrevilla009.vivara.videosessions.domain.Question
import io.github.adrianrevilla009.vivara.videosessions.domain.timeZoneOf
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.util.UUID

data class ItemsBody<T>(
    val items: List<T>,
)

data class CreatedBody(
    val id: UUID,
)

data class ProfessionalBody(
    val personId: UUID,
    val name: String,
    val title: String,
    val minutes: Long,
)

data class SlotsBody(
    val timeZone: String,
    val items: List<Instant>,
)

data class HoursBody(
    val day: String?,
    val from: String?,
    val to: String?,
)

data class OfferBody(
    val title: String?,
    val minutes: Long?,
    val pause: Long?,
    val timeZone: String?,
    val hours: List<HoursBody>?,
    val questions: List<String>?,
)

data class BookRequest(
    val professionalId: UUID?,
    val startsAt: Instant?,
)

data class BookForRequest(
    val name: String?,
    val startsAt: Instant?,
)

data class PersonBody(
    val personId: UUID,
    val name: String,
)

data class AppointmentBody(
    val id: UUID,
    val title: String,
    val professional: PersonBody,
    val client: PersonBody,
    val startsAt: Instant,
    val endsAt: Instant,
    val timeZone: String,
    val opensAt: Instant,
    val status: String,
    val questions: Int,
)

data class TicketBody(
    val url: String,
    val token: String,
)

data class EntryBody(
    val ticket: TicketBody?,
)

data class AnswerBody(
    val question: String,
    val answer: String,
)

data class AnswersRequest(
    val answers: List<String>?,
)

data class TextBody(
    val text: String?,
)

data class SummaryBody(
    val text: String?,
    val shared: Boolean?,
)

/** What the token calls the person; the address when it has no name. */
internal fun SignedInPerson.toPerson(): Person {
    val label = listOfNotNull(name, email).firstNotNullOfOrNull { Label.of(it.take(Label.MAX_LENGTH)) }
    return Person(id, label.orWrong("", "needs a name in the access token"))
}

internal fun Offer.toBody() =
    OfferBody(
        title = title.value,
        minutes = length.toMinutes(),
        pause = pause.toMinutes(),
        timeZone = zone.id,
        hours = hours.map { HoursBody(it.day.name, "${it.from}", "${it.to}") },
        questions = questions.map { it.value },
    )

internal fun OfferBody.toOffer(professional: Person): Offer {
    val openings =
        hours.orWrong("/hours").mapIndexed { index, one ->
            val day = DayOfWeek.entries.find { it.name == one.day }.orWrong("/hours/$index/day")
            val from = timeOf(one.from).orWrong("/hours/$index/from")
            val to = timeOf(one.to).orWrong("/hours/$index/to")
            if (from >= to) throw violation("/hours/$index/to", "is not after the beginning")
            Hours(day, from, to)
        }
    val asked = questions.orWrong("/questions").mapIndexed { i, one -> Question.of(one).orWrong("/questions/$i") }
    return try {
        Offer(
            professional,
            title?.let(Label::of).orWrong("/title"),
            minutesOf(minutes).orWrong("/minutes"),
            minutesOf(pause ?: 0).orWrong("/pause"),
            timeZone?.let(::timeZoneOf).orWrong("/timeZone"),
            openings,
            asked,
        )
    } catch (failure: IllegalArgumentException) {
        throw violation("", failure.message ?: "is not valid").apply { addSuppressed(failure) }
    }
}

/** The offer knows its limits; here only what no clock could count is refused. */
private fun minutesOf(count: Long?): Duration? =
    count?.takeIf { it in 0..Duration.ofDays(1).toMinutes() }?.let(Duration::ofMinutes)

private val TIME = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")

private fun timeOf(text: String?): LocalTime? = text?.takeIf(TIME::matches)?.let(LocalTime::parse)

internal fun Appointment.toBody() =
    AppointmentBody(
        id = id.value,
        title = title.value,
        professional = professional.toBody(),
        client = client.toBody(),
        startsAt = startsAt,
        endsAt = endsAt,
        timeZone = zone.id,
        opensAt = opensAt,
        status = status.name,
        questions = questions.size,
    )

private fun Person.toBody() = PersonBody(id.value, name.value)
