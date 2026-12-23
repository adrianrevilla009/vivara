package io.github.adrianrevilla009.vivara.booking.adapters.outbound

import io.github.adrianrevilla009.vivara.booking.application.Bookings
import io.github.adrianrevilla009.vivara.booking.application.Sessions
import io.github.adrianrevilla009.vivara.booking.application.Timetable
import io.github.adrianrevilla009.vivara.booking.application.TimetableEntry
import io.github.adrianrevilla009.vivara.booking.domain.Booking
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus
import io.github.adrianrevilla009.vivara.booking.domain.CheckInCode
import io.github.adrianrevilla009.vivara.booking.domain.ClassSession
import io.github.adrianrevilla009.vivara.booking.domain.ClassTypeId
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.RoomId
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.booking.domain.SessionStatus
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClassId
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.ZoneId

@Repository
class JdbcSessions(
    private val jdbc: JdbcClient,
) : Sessions {
    override fun add(session: ClassSession): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO session (id, tenant_id, type_id, name, location_id, place, time_zone, room_id,
                  instructor_id, instructor_name, starts_at, ends_at, capacity, opens_minutes, cancel_minutes, waitlist,
                  credits, weekly_id, status)
                VALUES (:id, $TENANT, :type, :name, :location, :place, :zone, :room,
                  :instructor, :instructorName, :start, :end, :capacity, :opens, :cancel, :waitlist, :credits, :weekly, :status)
                ON CONFLICT DO NOTHING
                """.trimIndent(),
            ).param("id", session.id.value)
            .param("type", session.type.value)
            .param("name", session.name.value)
            .param("location", session.location.value)
            .param("place", session.place.value)
            .param("zone", session.zone.id)
            .param("room", session.room.value)
            .params(session.instructor.columns())
            .param("start", session.startsAt.sql())
            .param("end", session.endsAt.sql())
            .param("capacity", session.capacity.value)
            .params(session.rules.columns())
            .param("weekly", session.weekly?.value)
            .param("status", session.status.name)
            .update() == 1

    override fun clashes(session: ClassSession): Boolean =
        jdbc
            .sql(
                """
                SELECT EXISTS (SELECT FROM session
                  WHERE status <> 'CANCELLED' AND starts_at < :end AND ends_at > :start
                    AND (room_id = :room OR instructor_id = :instructor::uuid))
                """.trimIndent(),
            ).param("start", session.startsAt.sql())
            .param("end", session.endsAt.sql())
            .param("room", session.room.value)
            .param("instructor", session.instructor?.person?.value)
            .query(Boolean::class.java)
            .single()

    override fun lock(id: SessionId): ClassSession? =
        jdbc
            .sql("SELECT * FROM session WHERE id = :id FOR UPDATE")
            .param("id", id.value)
            .query { row, _ -> row.toSession() }
            .optional()
            .orElse(null)

    override fun save(
        id: SessionId,
        status: SessionStatus,
    ) {
        jdbc
            .sql("UPDATE session SET status = :status WHERE id = :id")
            .param("id", id.value)
            .param("status", status.name)
            .update()
    }

    override fun comingOf(
        weekly: WeeklyClassId,
        now: Instant,
    ): List<ClassSession> =
        coming("weekly_id = :weekly", now).param("weekly", weekly.value).query { row, _ -> row.toSession() }.list()

    override fun comingAt(
        location: LocationId,
        now: Instant,
    ): List<ClassSession> =
        coming("location_id = :location", now)
            .param("location", location.value)
            .query { row, _ -> row.toSession() }
            .list()

    private fun coming(
        condition: String,
        now: Instant,
    ) = jdbc
        .sql("SELECT * FROM session WHERE $condition AND status = 'SCHEDULED' AND starts_at > :now ORDER BY starts_at")
        .param("now", now.sql())
}

private fun ResultSet.toSession() =
    ClassSession(
        id = SessionId(uuid("id")),
        type = ClassTypeId(uuid("type_id")),
        name = label("name"),
        location = LocationId(uuid("location_id")),
        place = label("place"),
        zone = ZoneId.of(getString("time_zone")),
        room = RoomId(uuid("room_id")),
        instructor = instructor(),
        startsAt = instant("starts_at"),
        endsAt = instant("ends_at"),
        capacity = capacity("capacity"),
        rules = rules(),
        weekly = uuidOrNull("weekly_id")?.let(::WeeklyClassId),
        status = SessionStatus.valueOf(getString("status")),
    )

@Repository
class JdbcBookings(
    private val jdbc: JdbcClient,
) : Bookings {
    override fun lockPerson(
        tenant: TenantId,
        person: ActorId,
    ) = jdbc.lock("person/$tenant/$person")

    override fun of(session: SessionId): List<Booking> =
        jdbc
            .sql("SELECT * FROM booking WHERE session_id = :session ORDER BY position")
            .param("session", session.value)
            .query { row, _ -> row.toBooking() }
            .list()

    override fun find(id: BookingId): Booking? = one("id = :value", id.value)

    override fun find(code: CheckInCode): Booking? = one("code = :value", code.value)

    private fun one(
        condition: String,
        value: Any,
    ): Booking? =
        jdbc
            .sql("SELECT * FROM booking WHERE $condition")
            .param("value", value)
            .query { row, _ -> row.toBooking() }
            .optional()
            .orElse(null)

    override fun upcoming(
        person: ActorId,
        now: Instant,
    ): List<Booking> =
        jdbc
            .sql(
                """
                SELECT b.* FROM booking b JOIN session s ON s.id = b.session_id
                WHERE b.person_id = :person AND b.status IN ('PAYING', 'BOOKED', 'WAITING') AND s.starts_at > :now
                """.trimIndent(),
            ).param("person", person.value)
            .param("now", now.sql())
            .query { row, _ -> row.toBooking() }
            .list()

    override fun strikes(
        person: ActorId,
        since: Instant,
    ): Int =
        jdbc
            .sql(
                """
                SELECT count(*) FROM booking b JOIN session s ON s.id = b.session_id
                WHERE b.person_id = :person AND b.status IN ('LATE_CANCELLED', 'MISSED') AND s.starts_at > :since
                """.trimIndent(),
            ).param("person", person.value)
            .param("since", since.sql())
            .query(Int::class.java)
            .single()

    override fun save(booking: Booking) {
        jdbc
            .sql(
                """
                INSERT INTO booking (id, tenant_id, session_id, person_id, status, code, booked_at, free_until, revision,
                  paying_since, moved_up)
                VALUES (:id, $TENANT, :session, :person, :status, :code, :booked, :free, :revision, :paying, :movedUp)
                ON CONFLICT (id) DO UPDATE
                SET status = excluded.status, free_until = excluded.free_until, revision = excluded.revision,
                  paying_since = excluded.paying_since, moved_up = excluded.moved_up
                """.trimIndent(),
            ).param("id", booking.id.value)
            .param("session", booking.session.value)
            .param("person", booking.person.value)
            .param("status", booking.status.name)
            .param("code", booking.code.value)
            .param("booked", booking.bookedAt.sql())
            .param("free", booking.freeUntil.sql())
            .param("revision", booking.revision)
            .param("paying", booking.payingSince?.sql())
            .param("movedUp", booking.movedUp)
            .update()
    }
}

private fun ResultSet.toBooking(prefix: String = "") =
    Booking(
        id = BookingId(uuid("${prefix}id")),
        session = SessionId(uuid("${prefix}session_id")),
        person = ActorId(uuid("${prefix}person_id")),
        status = BookingStatus.valueOf(getString("${prefix}status")),
        code = CheckInCode(getString("${prefix}code")),
        bookedAt = instant("${prefix}booked_at"),
        freeUntil = instant("${prefix}free_until"),
        revision = getLong("${prefix}revision"),
        payingSince = getTimestamp("${prefix}paying_since")?.toInstant(),
        movedUp = getBoolean("${prefix}moved_up"),
    )

@Repository
class JdbcTimetable(
    private val jdbc: JdbcClient,
) : Timetable {
    override fun between(
        from: Instant,
        to: Instant,
        person: ActorId,
    ): List<TimetableEntry> =
        jdbc
            .sql("$SELECT WHERE s.starts_at >= :from AND s.starts_at < :to ORDER BY s.starts_at, s.name, s.id")
            .param("from", from.sql())
            .param("to", to.sql())
            .param("person", person.value)
            .query { row, _ -> row.toEntry() }
            .list()

    override fun find(
        id: SessionId,
        person: ActorId,
    ): TimetableEntry? =
        jdbc
            .sql("$SELECT WHERE s.id = :id")
            .param("id", id.value)
            .param("person", person.value)
            .query { row, _ -> row.toEntry() }
            .optional()
            .orElse(null)

    override fun of(
        person: ActorId,
        from: Instant,
    ): List<TimetableEntry> =
        jdbc
            .sql("$SELECT WHERE m.id IS NOT NULL AND s.starts_at >= :from ORDER BY s.starts_at, s.id")
            .param("from", from.sql())
            .param("person", person.value)
            .query { row, _ -> row.toEntry() }
            .list()

    private fun ResultSet.toEntry() =
        TimetableEntry(
            session = toSession(),
            taken = getInt("taken"),
            waiting = getInt("waiting"),
            mine = uuidOrNull("my_id")?.let { toBooking("my_") },
        )

    private companion object {
        val SELECT =
            """
            SELECT s.*, c.taken, c.waiting,
              m.id AS my_id, m.session_id AS my_session_id, m.person_id AS my_person_id, m.status AS my_status,
              m.code AS my_code, m.booked_at AS my_booked_at, m.free_until AS my_free_until, m.revision AS my_revision,
              m.paying_since AS my_paying_since, m.moved_up AS my_moved_up
            FROM session s
            CROSS JOIN LATERAL (
              SELECT count(*) FILTER (WHERE b.status IN ('PAYING', 'BOOKED', 'ATTENDED', 'MISSED')) AS taken,
                count(*) FILTER (WHERE b.status = 'WAITING') AS waiting
              FROM booking b WHERE b.session_id = s.id
            ) c
            LEFT JOIN LATERAL (
              SELECT * FROM booking b WHERE b.session_id = s.id AND b.person_id = :person ORDER BY position DESC LIMIT 1
            ) m ON true
            """.trimIndent()
    }
}
