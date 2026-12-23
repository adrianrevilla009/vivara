package io.github.adrianrevilla009.vivara.booking.adapters.outbound

import io.github.adrianrevilla009.vivara.booking.application.ClassTypes
import io.github.adrianrevilla009.vivara.booking.application.Members
import io.github.adrianrevilla009.vivara.booking.application.Places
import io.github.adrianrevilla009.vivara.booking.application.Policies
import io.github.adrianrevilla009.vivara.booking.application.WeeklyClasses
import io.github.adrianrevilla009.vivara.booking.domain.ClassType
import io.github.adrianrevilla009.vivara.booking.domain.ClassTypeId
import io.github.adrianrevilla009.vivara.booking.domain.Location
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.Policy
import io.github.adrianrevilla009.vivara.booking.domain.Room
import io.github.adrianrevilla009.vivara.booking.domain.RoomId
import io.github.adrianrevilla009.vivara.booking.domain.Slot
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClass
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClassId
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Repository
class JdbcPlaces(
    private val jdbc: JdbcClient,
) : Places {
    override fun lockPlanning(tenant: TenantId) = jdbc.lock("planning/$tenant")

    override fun locations(): List<Location> =
        jdbc
            .sql("SELECT id, name, time_zone FROM location ORDER BY name, id")
            .query { row, _ -> row.toLocation("id", "name") }
            .list()

    override fun rooms(): List<Room> =
        jdbc
            .sql("SELECT id, location_id, name, capacity FROM room ORDER BY name, id")
            .query { row, _ -> row.toRoom("id", "name", "capacity") }
            .list()

    override fun add(location: Location) {
        jdbc
            .sql("INSERT INTO location (id, tenant_id, name, time_zone) VALUES (:id, $TENANT, :name, :zone)")
            .param("id", location.id.value)
            .param("name", location.name.value)
            .param("zone", location.zone.id)
            .update()
    }

    override fun add(room: Room) {
        jdbc
            .sql(
                "INSERT INTO room (id, tenant_id, location_id, name, capacity) " +
                    "VALUES (:id, $TENANT, :location, :name, :capacity)",
            ).param("id", room.id.value)
            .param("location", room.location.value)
            .param("name", room.name.value)
            .param("capacity", room.capacity.value)
            .update()
    }

    override fun closedDays(location: LocationId): Set<LocalDate> =
        jdbc
            .sql("SELECT date FROM closed_day WHERE location_id = :location AND date >= current_date - 1")
            .param("location", location.value)
            .query { row, _ -> row.getObject("date", LocalDate::class.java) }
            .set()

    override fun close(
        location: LocationId,
        date: LocalDate,
    ) = onDay(
        "INSERT INTO closed_day (tenant_id, location_id, date) VALUES ($TENANT, :location, :date) " +
            "ON CONFLICT DO NOTHING",
        location,
        date,
    )

    override fun reopen(
        location: LocationId,
        date: LocalDate,
    ) = onDay("DELETE FROM closed_day WHERE location_id = :location AND date = :date", location, date)

    private fun onDay(
        sql: String,
        location: LocationId,
        date: LocalDate,
    ) {
        jdbc
            .sql(sql)
            .param("location", location.value)
            .param("date", date)
            .update()
    }
}

private fun ResultSet.toLocation(
    id: String,
    name: String,
) = Location(LocationId(uuid(id)), label(name), ZoneId.of(getString("time_zone")))

private fun ResultSet.toRoom(
    id: String,
    name: String,
    capacity: String,
) = Room(RoomId(uuid(id)), LocationId(uuid("location_id")), label(name), capacity(capacity))

private fun ResultSet.toType(
    id: String,
    name: String,
) = ClassType(
    ClassTypeId(uuid(id)),
    label(name),
    Duration.ofMinutes(getLong("minutes")),
    capacity("capacity"),
    rules(),
)

@Repository
class JdbcClassTypes(
    private val jdbc: JdbcClient,
) : ClassTypes {
    override fun all(): List<ClassType> =
        jdbc
            .sql("SELECT * FROM class_type ORDER BY name, id")
            .query { row, _ -> row.toType("id", "name") }
            .list()

    override fun find(id: ClassTypeId): ClassType? =
        jdbc
            .sql("SELECT * FROM class_type WHERE id = :id")
            .param("id", id.value)
            .query { row, _ -> row.toType("id", "name") }
            .optional()
            .orElse(null)

    override fun add(type: ClassType) {
        jdbc
            .sql(
                """
                INSERT INTO class_type (id, tenant_id, name, minutes, capacity, opens_minutes, cancel_minutes, waitlist,
                  credits)
                VALUES (:id, $TENANT, :name, :minutes, :capacity, :opens, :cancel, :waitlist, :credits)
                """.trimIndent(),
            ).param("id", type.id.value)
            .param("name", type.name.value)
            .param("minutes", type.length.toMinutes())
            .param("capacity", type.capacity.value)
            .params(type.rules.columns())
            .update()
    }
}

@Repository
class JdbcWeeklyClasses(
    private val jdbc: JdbcClient,
) : WeeklyClasses {
    override fun all(): List<WeeklyClass> = jdbc.sql("$SELECT ORDER BY w.day, w.time, w.id").query(::weekly).list()

    override fun find(id: WeeklyClassId): WeeklyClass? =
        jdbc
            .sql("$SELECT WHERE w.id = :id")
            .param("id", id.value)
            .query(::weekly)
            .optional()
            .orElse(null)

    override fun add(weekly: WeeklyClass) {
        jdbc
            .sql(
                """
                INSERT INTO weekly_class (id, tenant_id, type_id, room_id, instructor_id, instructor_name,
                  day, time, valid_from, valid_until)
                VALUES (:id, $TENANT, :type, :room, :instructor, :instructorName, :day, :time, :from, :until)
                """.trimIndent(),
            ).param("id", weekly.id.value)
            .param("type", weekly.slot.type.id.value)
            .param("room", weekly.slot.room.id.value)
            .params(weekly.slot.instructor.columns())
            .param("day", weekly.day.value)
            .param("time", weekly.time)
            .param("from", weekly.from)
            .param("until", weekly.until)
            .update()
    }

    override fun remove(id: WeeklyClassId) {
        jdbc.sql("DELETE FROM weekly_class WHERE id = :id").param("id", id.value).update()
    }

    private fun weekly(
        row: ResultSet,
        @Suppress("UNUSED_PARAMETER") number: Int,
    ) = WeeklyClass(
        id = WeeklyClassId(row.uuid("weekly_id")),
        slot =
            Slot(
                row.toType("type_id", "type_name"),
                row.toLocation("location_id", "location_name"),
                row.toRoom("room_id", "room_name", "room_capacity"),
                row.instructor(),
            ),
        day = DayOfWeek.of(row.getInt("day")),
        time = row.getObject("time", LocalTime::class.java),
        from = row.getObject("valid_from", LocalDate::class.java),
        until = row.getObject("valid_until", LocalDate::class.java),
    )

    private companion object {
        val SELECT =
            """
            SELECT w.id AS weekly_id, w.day, w.time, w.valid_from, w.valid_until, w.instructor_id, w.instructor_name,
              t.id AS type_id, t.name AS type_name, t.minutes, t.capacity, t.opens_minutes, t.cancel_minutes, t.waitlist,
              t.credits,
              r.id AS room_id, r.name AS room_name, r.capacity AS room_capacity,
              l.id AS location_id, l.name AS location_name, l.time_zone
            FROM weekly_class w JOIN class_type t ON t.id = w.type_id
              JOIN room r ON r.id = w.room_id JOIN location l ON l.id = r.location_id
            """.trimIndent()
    }
}

@Repository
class JdbcPolicies(
    private val jdbc: JdbcClient,
) : Policies {
    override fun current(): Policy =
        jdbc
            .sql("SELECT most_upcoming, strikes FROM policy")
            .query { row, _ -> Policy(row.getInt("most_upcoming"), row.getInt("strikes")) }
            .optional()
            .orElse(Policy.DEFAULT)

    override fun set(policy: Policy) {
        jdbc
            .sql(
                """
                INSERT INTO policy (tenant_id, most_upcoming, strikes) VALUES ($TENANT, :most, :strikes)
                ON CONFLICT (tenant_id) DO UPDATE
                SET most_upcoming = excluded.most_upcoming, strikes = excluded.strikes
                """.trimIndent(),
            ).param("most", policy.mostUpcoming)
            .param("strikes", policy.strikes)
            .update()
    }
}

@Repository
class JdbcMembers(
    private val jdbc: JdbcClient,
) : Members {
    override fun note(
        person: ActorId,
        here: Boolean,
        at: Instant,
    ): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO member (tenant_id, person_id, here, noted_at) VALUES ($TENANT, :person, :here, :at)
                ON CONFLICT (tenant_id, person_id) DO UPDATE SET here = excluded.here, noted_at = excluded.noted_at
                WHERE excluded.noted_at >= member.noted_at
                """.trimIndent(),
            ).param("person", person.value)
            .param("here", here)
            .param("at", at.sql())
            .update() == 1

    override fun hasLeft(person: ActorId): Boolean =
        jdbc
            .sql("SELECT EXISTS (SELECT FROM member WHERE person_id = :person AND NOT here)")
            .param("person", person.value)
            .query(Boolean::class.java)
            .single()
}
