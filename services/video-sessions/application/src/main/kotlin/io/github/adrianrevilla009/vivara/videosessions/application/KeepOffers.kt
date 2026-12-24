package io.github.adrianrevilla009.vivara.videosessions.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.videosessions.domain.Label
import io.github.adrianrevilla009.vivara.videosessions.domain.Offer
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import java.time.Instant

/** What professionals offer, and when they are free. */
class KeepOffers(
    private val work: Work,
    private val offers: Offers,
    private val appointments: Appointments,
    private val members: Members,
    private val time: TimeSource,
) {
    fun professionals(context: RequestContext): List<Offer> =
        work.run(context.tenantId) { offers.all().filterNot { members.offersNoMore(it.professional.id) } }

    /** Free beginnings. What the person who asks has planned themselves is not free for them either. */
    fun slots(
        context: RequestContext,
        professional: ActorId,
    ): Outcome<Refusal, Pair<Offer, List<Instant>>> =
        work.run(context.tenantId) {
            val now = time.now()
            offers.of(professional)?.takeUnless { members.offersNoMore(professional) }?.let {
                Outcome.success(it to it.slots(appointments.busy(setOf(professional, context.person), now), now))
            } ?: refused(Refusal.NOT_FOUND)
        }

    fun mine(context: RequestContext): Outcome<Refusal, Offer> =
        context.ifMay(APPOINTMENTS_MANAGE) {
            work.run(context.tenantId) {
                offers.of(context.person)?.let { Outcome.success(it) } ?: refused(Refusal.NOT_FOUND)
            }
        }

    /** [offer] gets the professional, whom only the token knows. */
    fun change(
        context: RequestContext,
        name: Label,
        offer: (Person) -> Offer,
    ): Outcome<Refusal, Unit> =
        context.ifMay(APPOINTMENTS_MANAGE) {
            work.run(context.tenantId) {
                members.lock(context.tenantId, setOf(context.person))
                if (members.offersNoMore(context.person)) {
                    refused(Refusal.NOT_ALLOWED)
                } else {
                    offers.save(offer(Person(context.person, name)))
                    Outcome.success(Unit)
                }
            }
        }

    fun withdraw(context: RequestContext): Outcome<Refusal, Unit> =
        context.ifMay(APPOINTMENTS_MANAGE) {
            work.run(context.tenantId) { offers.remove(context.person) }
            Outcome.success(Unit)
        }
}
