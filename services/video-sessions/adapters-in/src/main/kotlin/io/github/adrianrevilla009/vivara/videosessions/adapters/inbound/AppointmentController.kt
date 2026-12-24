package io.github.adrianrevilla009.vivara.videosessions.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.security.SignedInPerson
import io.github.adrianrevilla009.vivara.videosessions.application.BookAppointments
import io.github.adrianrevilla009.vivara.videosessions.application.HoldSessions
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Label
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** Implements the appointments of `contracts/openapi/video-sessions/v1.yaml`. */
@RestController
class AppointmentController(
    private val book: BookAppointments,
    private val hold: HoldSessions,
) {
    @GetMapping("/v1/appointments")
    fun mine(context: RequestContext): ItemsBody<AppointmentBody> = ItemsBody(book.mine(context).map { it.toBody() })

    @PostMapping("/v1/appointments")
    @ResponseStatus(HttpStatus.CREATED)
    fun book(
        context: RequestContext,
        me: SignedInPerson,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: BookRequest,
    ): CreatedBody {
        val professional = ActorId(request.professionalId.orWrong("/professionalId"))
        val startsAt = request.startsAt.orWrong("/startsAt")
        return CreatedBody(book.book(context, keyOf(key), me.toPerson(), professional, startsAt).orRefuse().value)
    }

    @PostMapping("/v1/me/clients/{id}/appointments")
    @ResponseStatus(HttpStatus.CREATED)
    fun bookFor(
        context: RequestContext,
        @PathVariable id: String,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: BookForRequest,
    ): CreatedBody {
        val client = Person(parsed("id") { ActorId.parse(id) }, request.name?.let(Label::of).orWrong("/name"))
        val startsAt = request.startsAt.orWrong("/startsAt")
        return CreatedBody(book.bookFor(context, keyOf(key), client, startsAt).orRefuse().value)
    }

    @GetMapping("/v1/appointments/{id}")
    fun find(
        context: RequestContext,
        @PathVariable id: String,
    ): AppointmentBody = book.find(context, idOf(id)).orRefuse().toBody()

    @DeleteMapping("/v1/appointments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun cancel(
        context: RequestContext,
        @PathVariable id: String,
    ) = book.cancel(context, idOf(id)).orRefuse()

    @PostMapping("/v1/appointments/{id}/opening")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun open(
        context: RequestContext,
        @PathVariable id: String,
    ) = hold.open(context, idOf(id)).orRefuse()

    @PostMapping("/v1/appointments/{id}/end")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun end(
        context: RequestContext,
        @PathVariable id: String,
    ) = hold.end(context, idOf(id)).orRefuse()

    @PostMapping("/v1/appointments/{id}/ticket")
    fun ticket(
        context: RequestContext,
        @PathVariable id: String,
    ): EntryBody =
        EntryBody(
            hold
                .enter(context, idOf(id))
                .orRefuse()
                .ticket
                ?.let { TicketBody(it.url, it.token) },
        )

    private fun keyOf(key: String) = parsed("Idempotency-Key") { IdempotencyKey(key) }
}

internal fun idOf(id: String) = parsed("id") { AppointmentId.parse(id) }
