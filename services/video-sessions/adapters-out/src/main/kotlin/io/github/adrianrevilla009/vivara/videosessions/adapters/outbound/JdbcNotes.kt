package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.videosessions.application.Consents
import io.github.adrianrevilla009.vivara.videosessions.application.Notes
import io.github.adrianrevilla009.vivara.videosessions.application.Summary
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.FreeText
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.module.kotlin.readValue
import java.time.Instant

/** The policies of the tables decide who sees a row; no query here repeats them. */
@Repository
class JdbcNotes(
    private val jdbc: JdbcClient,
) : Notes {
    override fun answers(id: AppointmentId): List<FreeText> =
        jdbc
            .sql("SELECT answers FROM answers WHERE appointment_id = :id")
            .param("id", id.value)
            .query(String::class.java)
            .optional()
            .map { JSON.readValue<List<String>>(it).map(::stored) }
            .orElse(emptyList())

    override fun answer(
        appointment: Appointment,
        answers: List<FreeText>,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO answers (appointment_id, tenant_id, professional, client, answers)
                VALUES (:id, $TENANT, :professional, :client, :answers::jsonb)
                ON CONFLICT (appointment_id) DO UPDATE SET answers = excluded.answers
                """.trimIndent(),
            ).param("id", appointment.id.value)
            .param("professional", appointment.professional.id.value)
            .param("client", appointment.client.id.value)
            .param("answers", JSON.writeValueAsString(answers.map { it.value }))
            .update()
    }

    override fun note(id: AppointmentId): FreeText? =
        jdbc
            .sql("SELECT text FROM private_note WHERE appointment_id = :id")
            .param("id", id.value)
            .query(String::class.java)
            .optional()
            .map(::stored)
            .orElse(null)

    override fun write(
        appointment: Appointment,
        note: FreeText,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO private_note (appointment_id, tenant_id, professional, text)
                VALUES (:id, $TENANT, :professional, :text)
                ON CONFLICT (appointment_id) DO UPDATE SET text = excluded.text
                """.trimIndent(),
            ).param("id", appointment.id.value)
            .param("professional", appointment.professional.id.value)
            .param("text", note.value)
            .update()
    }

    override fun summary(id: AppointmentId): Summary? =
        jdbc
            .sql("SELECT text, shared FROM summary WHERE appointment_id = :id")
            .param("id", id.value)
            .query { row, _ -> Summary(stored(row.getString("text")), row.getBoolean("shared")) }
            .optional()
            .orElse(null)

    override fun write(
        appointment: Appointment,
        summary: Summary,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO summary (appointment_id, tenant_id, professional, client, text, shared)
                VALUES (:id, $TENANT, :professional, :client, :text, :shared)
                ON CONFLICT (appointment_id) DO UPDATE SET text = excluded.text,
                  shared = summary.shared OR excluded.shared
                """.trimIndent(),
            ).param("id", appointment.id.value)
            .param("professional", appointment.professional.id.value)
            .param("client", appointment.client.id.value)
            .param("text", summary.text.value)
            .param("shared", summary.shared)
            .update()
    }

    private fun stored(text: String) = checkNotNull(FreeText.note(text)) { "A stored text" }
}

@Repository
class JdbcConsents(
    private val jdbc: JdbcClient,
) : Consents {
    override fun agreedTo(person: ActorId): Int? {
        // Whoever takes the consent back waits until what is being written is there.
        jdbc.lock("consent:$person", shared = true)
        return jdbc
            .sql("SELECT version FROM health_consent WHERE person_id = :person AND version IS NOT NULL")
            .param("person", person.value)
            .query(Int::class.java)
            .optional()
            .orElse(null)
    }

    override fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    ) {
        jdbc.lock("consent:$person")
        jdbc
            .sql(
                """
                INSERT INTO health_consent AS known (person_id, tenant_id, version, decided_at)
                VALUES (:person, :tenant, :version, :at)
                ON CONFLICT (person_id) DO UPDATE SET version = excluded.version, decided_at = excluded.decided_at
                WHERE known.decided_at <= excluded.decided_at
                """.trimIndent(),
            ).param("person", person.value)
            .param("tenant", TenantId.PLATFORM.value)
            .param("version", version)
            .param("at", at.sql())
            .update()
    }
}
