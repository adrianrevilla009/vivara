package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.NewSession
import io.github.adrianrevilla009.vivara.booking.application.NewWeeklyClass
import io.github.adrianrevilla009.vivara.booking.application.Placement
import io.github.adrianrevilla009.vivara.booking.application.PlanClasses
import io.github.adrianrevilla009.vivara.booking.domain.ClassTypeId
import io.github.adrianrevilla009.vivara.booking.domain.Instructor
import io.github.adrianrevilla009.vivara.booking.domain.Label
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.RoomId
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClass
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClassId
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.security.OpenToKeys
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

data class InstructorMessage(
    val personId: String?,
    val name: String?,
)

data class WeeklyClassRequest(
    val typeId: String?,
    val roomId: String?,
    val instructor: InstructorMessage?,
    val day: String?,
    val time: String?,
    val from: String?,
    val until: String?,
)

data class WeeklyClassMessage(
    val id: String,
    val name: String,
    val place: String,
    val room: String,
    val instructor: InstructorMessage?,
    val day: String,
    val time: String,
    val from: String,
    val until: String?,
)

data class SessionRequest(
    val typeId: String?,
    val roomId: String?,
    val instructor: InstructorMessage?,
    val date: String?,
    val time: String?,
)

/** Implements the weekly plan, single classes and closed days of `contracts/openapi/booking/v1.yaml`. */
@RestController
class PlanController(
    private val plan: PlanClasses,
) {
    @OpenToKeys
    @PutMapping("/v1/locations/{id}/closed-days/{date}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun close(
        context: RequestContext,
        @PathVariable id: String,
        @PathVariable date: String,
    ) = plan.close(context, parsed("id") { LocationId.parse(id) }, parsed("date") { planDate(date) }).orRefuse()

    @OpenToKeys
    @DeleteMapping("/v1/locations/{id}/closed-days/{date}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun reopen(
        context: RequestContext,
        @PathVariable id: String,
        @PathVariable date: String,
    ) = plan.reopen(context, parsed("id") { LocationId.parse(id) }, parsed("date") { planDate(date) }).orRefuse()

    @OpenToKeys
    @GetMapping("/v1/weekly-classes")
    fun weekly(context: RequestContext) = Items(plan.weekly(context).orRefuse().map { it.weeklyMessage() })

    @OpenToKeys
    @PostMapping("/v1/weekly-classes")
    @ResponseStatus(HttpStatus.CREATED)
    fun addWeekly(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: WeeklyClassRequest,
    ) = Created("${plan.addWeekly(context, key(key), request.toWeekly()).orRefuse()}")

    @OpenToKeys
    @DeleteMapping("/v1/weekly-classes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun endWeekly(
        context: RequestContext,
        @PathVariable id: String,
    ) = plan.endWeekly(context, parsed("id") { WeeklyClassId.parse(id) }).orRefuse()

    @OpenToKeys
    @PostMapping("/v1/classes")
    @ResponseStatus(HttpStatus.CREATED)
    fun addSession(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: SessionRequest,
    ): Created {
        val placement = placement(request.typeId, request.roomId, request.instructor)
        val new =
            NewSession(placement, request.date.field("/date", ::planDate), request.time.field("/time", ::planTime))
        return Created("${plan.addSession(context, key(key), new).orRefuse()}")
    }
}

private const val FIRST_YEAR = 2000
private const val LAST_YEAR = 2199

private fun planDate(text: String): LocalDate =
    LocalDate.parse(text).also { require(it.year in FIRST_YEAR..LAST_YEAR) { "Out of range" } }

private fun planTime(text: String): LocalTime = LocalTime.parse(text).truncatedTo(ChronoUnit.MINUTES)

private fun WeeklyClassRequest.toWeekly(): NewWeeklyClass {
    val from = from.field("/from", ::planDate)
    return NewWeeklyClass(
        placement = placement(typeId, roomId, instructor),
        day = day.field("/day") { DayOfWeek.valueOf(it) },
        time = time.field("/time", ::planTime),
        from = from,
        until = until.optional("/until") { text -> planDate(text).takeIf { it >= from } },
    )
}

private fun placement(
    type: String?,
    room: String?,
    instructor: InstructorMessage?,
) = Placement(
    type.field("/typeId", ClassTypeId::parse),
    room.field("/roomId", RoomId::parse),
    instructor?.let {
        Instructor(
            it.personId.field("/instructor/personId", ActorId::parse),
            it.name.field("/instructor/name", Label::of),
        )
    },
)

private fun Instructor.toMessage() = InstructorMessage("$person", "$name")

private fun WeeklyClass.weeklyMessage() =
    WeeklyClassMessage(
        id = "$id",
        name = "${slot.type.name}",
        place = "${slot.location.name}",
        room = "${slot.room.name}",
        instructor = slot.instructor?.toMessage(),
        day = day.name,
        time = "$time",
        from = "$from",
        until = until?.toString(),
    )
