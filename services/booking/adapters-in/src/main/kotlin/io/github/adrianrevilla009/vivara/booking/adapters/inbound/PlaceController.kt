package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.KeepPlaces
import io.github.adrianrevilla009.vivara.booking.application.NewClassType
import io.github.adrianrevilla009.vivara.booking.application.Site
import io.github.adrianrevilla009.vivara.booking.domain.BookingRules
import io.github.adrianrevilla009.vivara.booking.domain.Capacity
import io.github.adrianrevilla009.vivara.booking.domain.ClassType
import io.github.adrianrevilla009.vivara.booking.domain.Label
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.Policy
import io.github.adrianrevilla009.vivara.booking.domain.timeZoneOf
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.security.OpenToKeys
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Duration

data class NewLocationRequest(
    val name: String?,
    val timeZone: String?,
)

data class NewRoomRequest(
    val name: String?,
    val capacity: Int?,
)

data class RoomMessage(
    val id: String,
    val name: String,
    val capacity: Int,
)

data class LocationMessage(
    val id: String,
    val name: String,
    val timeZone: String,
    val rooms: List<RoomMessage>,
    val closedDays: List<String>,
)

data class Items<T>(
    val items: List<T>,
)

data class ClassTypeRequest(
    val name: String?,
    val minutes: Long?,
    val capacity: Int?,
    val opensHoursBefore: Long?,
    val cancelHoursBefore: Long?,
    val waitlist: Int?,
    val credits: Int? = null,
)

data class ClassTypeMessage(
    val id: String,
    val name: String,
    val minutes: Long,
    val capacity: Int,
    val opensHoursBefore: Long,
    val cancelHoursBefore: Long,
    val waitlist: Int,
    val credits: Int,
)

data class PolicyMessage(
    val mostUpcoming: Int?,
    val strikes: Int?,
)

/** Implements places, types of class and rules of `contracts/openapi/booking/v1.yaml`. */
@RestController
class PlaceController(
    private val places: KeepPlaces,
) {
    @OpenToKeys
    @GetMapping("/v1/locations")
    fun locations(context: RequestContext) = Items(places.sites(context).map { it.siteMessage() })

    @OpenToKeys
    @PostMapping("/v1/locations")
    @ResponseStatus(HttpStatus.CREATED)
    fun addLocation(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: NewLocationRequest,
    ): Created {
        val name = request.name.field("/name", Label::of)
        val zone = request.timeZone.field("/timeZone", ::timeZoneOf)
        return Created("${places.addLocation(context, key(key), name, zone).orRefuse()}")
    }

    @OpenToKeys
    @PostMapping("/v1/locations/{id}/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    fun addRoom(
        context: RequestContext,
        @PathVariable id: String,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: NewRoomRequest,
    ): Created {
        val location = parsed("id") { LocationId.parse(id) }
        val name = request.name.field("/name", Label::of)
        val capacity = request.capacity.field("/capacity", Capacity::of)
        return Created("${places.addRoom(context, key(key), location, name, capacity).orRefuse()}")
    }

    @OpenToKeys
    @GetMapping("/v1/class-types")
    fun types(context: RequestContext) = Items(places.types(context).map { it.typeMessage() })

    @OpenToKeys
    @PostMapping("/v1/class-types")
    @ResponseStatus(HttpStatus.CREATED)
    fun addType(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: ClassTypeRequest,
    ) = Created("${places.addType(context, key(key), request.toType()).orRefuse()}")

    @GetMapping("/v1/policy")
    fun policy(context: RequestContext) = places.policy(context).let { PolicyMessage(it.mostUpcoming, it.strikes) }

    @PutMapping("/v1/policy")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setPolicy(
        context: RequestContext,
        @RequestBody request: PolicyMessage,
    ) {
        val most = request.mostUpcoming.field("/mostUpcoming") { it.takeIf { most -> most in 1..Policy.MOST } }
        val strikes = request.strikes.field("/strikes") { it.takeIf { strikes -> strikes in 0..Policy.MOST } }
        places.setPolicy(context, Policy(most, strikes)).orRefuse()
    }
}

private fun ClassTypeRequest.toType(): NewClassType {
    val rules = BookingRules(ONE_DAY, Duration.ZERO, 0)
    val length = minutes.field("/minutes") { ofMinutes(it).takeIf { l -> l in ClassType.SHORTEST..ClassType.LONGEST } }
    return NewClassType(
        name = name.field("/name", Label::of),
        length = length,
        capacity = capacity.field("/capacity", Capacity::of),
        // Each value is checked by the rules themselves; one at a time tells which one is wrong.
        rules =
            BookingRules(
                opensHoursBefore.field("/opensHoursBefore") { rules.copy(opensBefore = ofHours(it)).opensBefore },
                cancelHoursBefore.field("/cancelHoursBefore") { rules.copy(cancelBefore = ofHours(it)).cancelBefore },
                waitlist.field("/waitlist") { rules.copy(waitlist = it).waitlist },
                credits?.field("/credits") { rules.copy(credits = it).credits } ?: 0,
            ),
    )
}

private val ONE_DAY = Duration.ofDays(1)

private fun ofMinutes(minutes: Long) = Duration.ofMinutes(minutes)

private fun ofHours(hours: Long) = Duration.ofHours(hours)

private fun Site.siteMessage() =
    LocationMessage(
        id = "${location.id}",
        name = "${location.name}",
        timeZone = location.zone.id,
        rooms = rooms.map { RoomMessage("${it.id}", "${it.name}", it.capacity.value) },
        closedDays = closed.map { "$it" },
    )

private fun ClassType.typeMessage() =
    ClassTypeMessage(
        id = "$id",
        name = "$name",
        minutes = length.toMinutes(),
        capacity = capacity.value,
        opensHoursBefore = rules.opensBefore.toHours(),
        cancelHoursBefore = rules.cancelBefore.toHours(),
        waitlist = rules.waitlist,
        credits = rules.credits,
    )
