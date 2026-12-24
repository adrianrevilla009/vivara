package io.github.adrianrevilla009.vivara.videosessions.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.security.SignedInPerson
import io.github.adrianrevilla009.vivara.videosessions.application.KeepOffers
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** Implements the offers of `contracts/openapi/video-sessions/v1.yaml`. */
@RestController
class OfferController(
    private val keep: KeepOffers,
) {
    @GetMapping("/v1/professionals")
    fun professionals(context: RequestContext): ItemsBody<ProfessionalBody> =
        ItemsBody(
            keep.professionals(context).map {
                ProfessionalBody(
                    it.professional.id.value,
                    it.professional.name.value,
                    it.title.value,
                    it.length.toMinutes(),
                )
            },
        )

    @GetMapping("/v1/professionals/{id}/slots")
    fun slots(
        context: RequestContext,
        @PathVariable id: String,
    ): SlotsBody {
        val (offer, slots) = keep.slots(context, parsed("id") { ActorId.parse(id) }).orRefuse()
        return SlotsBody(offer.zone.id, slots)
    }

    @GetMapping("/v1/me/offer")
    fun mine(context: RequestContext): OfferBody = keep.mine(context).orRefuse().toBody()

    @PutMapping("/v1/me/offer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun change(
        context: RequestContext,
        me: SignedInPerson,
        @RequestBody request: OfferBody,
    ) = keep.change(context, me.toPerson().name, request::toOffer).orRefuse()

    @DeleteMapping("/v1/me/offer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun withdraw(context: RequestContext) = keep.withdraw(context).orRefuse()
}
