package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.videosessions.application.Appointments
import io.github.adrianrevilla009.vivara.videosessions.application.RoomBook
import io.github.adrianrevilla009.vivara.videosessions.application.Rounds
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Busy
import io.github.adrianrevilla009.vivara.videosessions.domain.Status
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.ZoneId

@Repository
class JdbcAppointments(
    private val jdbc: JdbcClient,
) : Appointments {
    override fun find(id: AppointmentId): Appointment? = jdbc.one("SELECT * FROM appointment WHERE id = :id", id)

    override fun lock(id: AppointmentId): Appointment? =
        jdbc.one("SELECT * FROM appointment WHERE id = :id FOR UPDATE", id)

    override fun of(
        person: ActorId,
        since: Instant,
    ): List<Appointment> = list("ends_at > :since", person, since)

    override fun coming(
        person: ActorId,
        now: Instant,
    ): List<Appointment> = list("starts_at > :since AND status = 'BOOKED'", person, now)

    override fun countMade(
        client: ActorId,
        since: Instant,
    ): Int =
        jdbc
            .sql("SELECT count(*) FROM appointment WHERE client = :client AND booked_at > :since")
            .param("client", client.value)
            .param("since", since.sql())
            .query(Int::class.java)
            .single()

    override fun unfinished(person: ActorId): List<Appointment> =
        list("ends_at > :since AND status IN ('BOOKED', 'OPEN')", person, Instant.EPOCH)

    private fun list(
        condition: String,
        person: ActorId,
        since: Instant,
    ): List<Appointment> =
        jdbc
            .sql(
                """
                SELECT * FROM appointment WHERE (professional = :person OR client = :person) AND $condition
                ORDER BY starts_at, id
                """.trimIndent(),
            ).param("person", person.value)
            .param("since", since.sql())
            .query { row, _ -> row.appointment() }
            .list()

    override fun busy(
        people: Collection<ActorId>,
        now: Instant,
    ): List<Busy> =
        jdbc
            .sql(
                """
                SELECT DISTINCT lower(period) AS begins, upper(period) AS ends FROM attendance
                WHERE person_id IN (:people) AND upper(period) > :now
                """.trimIndent(),
            ).param("people", people.map { it.value })
            .param("now", now.sql())
            .query { row, _ -> Busy(row.instant("begins"), row.instant("ends")) }
            .list()

    override fun add(
        appointment: Appointment,
        now: Instant,
    ): Boolean {
        jdbc
            .sql(
                """
                INSERT INTO appointment (id, tenant_id, professional, professional_name, client, client_name, title,
                  time_zone, starts_at, ends_at, questions, status, revision, booked_at)
                VALUES (:id, $TENANT, :professional, :professionalName, :client, :clientName, :title,
                  :zone, :starts, :ends, :questions::jsonb, :status, :revision, :now)
                """.trimIndent(),
            ).param("id", appointment.id.value)
            .param("professional", appointment.professional.id.value)
            .param("professionalName", appointment.professional.name.value)
            .param("client", appointment.client.id.value)
            .param("clientName", appointment.client.name.value)
            .param("title", appointment.title.value)
            .param("zone", appointment.zone.id)
            .param("starts", appointment.startsAt.sql())
            .param("ends", appointment.endsAt.sql())
            .param("questions", appointment.questions.toJson())
            .param("status", appointment.status.name)
            .param("revision", appointment.revision)
            .param("now", now.sql())
            .update()
        val free = listOf(appointment.professional.id, appointment.client.id).count { jdbc.attend(appointment, it) }
        if (free < 2) {
            // Its attendances go with it. The refusal keeps the transaction and its other work alive.
            jdbc.sql("DELETE FROM appointment WHERE id = :id").param("id", appointment.id.value).update()
        }
        return free == 2
    }

    /** Only the state of an appointment changes. Once it is over, its time is free again. */
    override fun save(appointment: Appointment) {
        jdbc
            .sql("UPDATE appointment SET status = :status, revision = :revision WHERE id = :id")
            .param("id", appointment.id.value)
            .param("status", appointment.status.name)
            .param("revision", appointment.revision)
            .update()
        if (appointment.isOver) {
            jdbc.sql("DELETE FROM attendance WHERE appointment_id = :id").param("id", appointment.id.value).update()
        }
    }
}

@Repository
class JdbcRoomBook(
    private val jdbc: JdbcClient,
    private val transaction: TenantTransaction,
) : Rounds,
    RoomBook {
    override fun opened(id: AppointmentId) {
        jdbc.sql("UPDATE appointment SET room_since = now() WHERE id = :id").param("id", id.value).update()
    }

    override fun closed(id: AppointmentId) {
        jdbc
            .sql("UPDATE appointment SET room_since = NULL WHERE id = :id AND status <> 'OPEN'")
            .param("id", id.value)
            .update()
    }

    override fun claim(id: AppointmentId): Boolean =
        jdbc.sql("UPDATE appointment SET room_since = now() WHERE id = :id AND $LEFT").param("id", id.value).update() ==
            1

    override fun overdue(end: Instant): List<Pair<TenantId, AppointmentId>> =
        found("status = 'OPEN' AND ends_at < :end", mapOf("end" to end.sql()))

    /** Not in the first minutes: somebody may be opening it right now. */
    override fun leftRooms(): List<Pair<TenantId, AppointmentId>> = found(LEFT, emptyMap())

    private fun found(
        condition: String,
        values: Map<String, Any>,
    ): List<Pair<TenantId, AppointmentId>> =
        transaction.executeAcrossTenants(Actor.System) {
            jdbc
                .sql("SELECT tenant_id, id FROM appointment WHERE room_since IS NOT NULL AND $condition")
                .params(values)
                .query { row, _ -> TenantId(row.uuid("tenant_id")) to AppointmentId(row.uuid("id")) }
                .list()
        }

    private companion object {
        const val LEFT = "status <> 'OPEN' AND room_since < now() - interval '2 minutes'"
    }
}

private fun JdbcClient.attend(
    appointment: Appointment,
    person: ActorId,
): Boolean =
    sql(
        """
        INSERT INTO attendance (appointment_id, tenant_id, person_id, period)
        VALUES (:id, $TENANT, :person, tstzrange(:starts, :ends)) ON CONFLICT DO NOTHING
        """.trimIndent(),
    ).param("id", appointment.id.value)
        .param("person", person.value)
        .param("starts", appointment.startsAt.sql())
        .param("ends", appointment.endsAt.sql())
        .update() == 1

private fun JdbcClient.one(
    sql: String,
    id: AppointmentId,
): Appointment? =
    sql(sql)
        .param("id", id.value)
        .query { row, _ -> row.appointment() }
        .optional()
        .orElse(null)

private fun ResultSet.appointment() =
    Appointment(
        id = AppointmentId(uuid("id")),
        professional = person("professional", "professional_name"),
        client = person("client", "client_name"),
        title = label("title"),
        zone = ZoneId.of(getString("time_zone")),
        startsAt = instant("starts_at"),
        endsAt = instant("ends_at"),
        questions = questions(),
        status = Status.valueOf(getString("status")),
        revision = getLong("revision"),
    )
