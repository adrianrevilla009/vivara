package io.github.adrianrevilla009.vivara.notification.domain

import java.time.format.DateTimeFormatter
import java.util.Locale

data class Text(
    val subject: String,
    val body: String,
    val page: Page = Page.BOOKINGS,
)

/** The words of every message. Change a text here, in both languages. */
object Wording {
    private val spanish = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM, HH:mm", Locale.forLanguageTag("es-ES"))
    private val english = DateTimeFormatter.ofPattern("EEEE, d MMMM, HH:mm", Locale.UK)

    fun of(
        kind: Kind,
        about: ClassFacts,
        language: Language,
    ): Text {
        val start = about.startsAt.atZone(about.zone)
        return when (language) {
            Language.SPANISH -> {
                Text(
                    spanish(kind, about.name),
                    if (kind == Kind.MESSAGES_WAITING) {
                        "Abre la aplicación para leerlo."
                    } else {
                        "${about.name}\n${start.format(spanish)}\n${about.place.ifEmpty { "Videollamada" }}"
                    },
                    kind.page,
                )
            }

            Language.ENGLISH -> {
                Text(
                    english(kind, about.name),
                    if (kind == Kind.MESSAGES_WAITING) {
                        "Open the app to read it."
                    } else {
                        "${about.name}\n${start.format(english)}\n${about.place.ifEmpty { "Video call" }}"
                    },
                    kind.page,
                )
            }
        }
    }

    private fun spanish(
        kind: Kind,
        name: String,
    ) = when (kind) {
        Kind.CONFIRMED -> "Reserva confirmada: $name"
        Kind.PROMOTED -> "Tienes plaza: $name"
        Kind.CLASS_CANCELLED -> "Clase cancelada: $name"
        Kind.APPOINTMENT_BOOKED -> "Nueva cita: $name"
        Kind.APPOINTMENT_CANCELLED -> "Cita cancelada: $name"
        Kind.REMINDER, Kind.APPOINTMENT_REMINDER -> "Recordatorio: $name"
        Kind.MESSAGES_WAITING -> "Tienes un mensaje: $name"
    }

    private fun english(
        kind: Kind,
        name: String,
    ) = when (kind) {
        Kind.CONFIRMED -> "Booking confirmed: $name"
        Kind.PROMOTED -> "You have a place: $name"
        Kind.CLASS_CANCELLED -> "Class cancelled: $name"
        Kind.APPOINTMENT_BOOKED -> "New appointment: $name"
        Kind.APPOINTMENT_CANCELLED -> "Appointment cancelled: $name"
        Kind.REMINDER, Kind.APPOINTMENT_REMINDER -> "Reminder: $name"
        Kind.MESSAGES_WAITING -> "You have a message: $name"
    }
}
