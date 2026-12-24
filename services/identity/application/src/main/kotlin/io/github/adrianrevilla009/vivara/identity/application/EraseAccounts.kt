package io.github.adrianrevilla009.vivara.identity.application

import io.github.adrianrevilla009.vivara.identity.domain.Erasure
import io.github.adrianrevilla009.vivara.identity.domain.ErasureId
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.temporal.ChronoUnit

/** One for each person who deleted their account. It stays, so that a restored backup can forget them again. */
interface Erasures {
    /** Makes other changes of it wait until the transaction ends. */
    fun of(person: ActorId): Erasure?

    fun add(erasure: Erasure)

    fun save(erasure: Erasure)
}

fun interface ErasureRequests {
    /** Asks every service to remove what it holds about the person. */
    fun ask(erasure: Erasure)
}

/** Takes the wish to be forgotten and follows it until every one of the [services] has answered. */
class EraseAccounts(
    private val work: Work,
    private val people: People,
    private val erasures: Erasures,
    private val requests: ErasureRequests,
    private val services: Set<String>,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Repeating it changes nothing. */
    fun request(person: ActorId) {
        work.asPerson(person) {
            people.arrive(person) // two requests at once wait for each other
            if (erasures.of(person) == null) {
                val new = Erasure.begin(ErasureId(ids.next()), person, now())
                erasures.add(new)
                requests.ask(new)
            }
        }
    }

    /** A [service] is done with a round. */
    fun answered(
        person: ActorId,
        erasure: ErasureId,
        service: String,
        round: Int,
    ) {
        change(person, erasure) { it.answered(service, round) }
    }

    /** Goes on with every erasure that waited long enough; returns how many are late. */
    fun goOn(): Int {
        val open = work.openErasures()
        open.forEach { found ->
            change(found.person, found.id) { erasure ->
                erasure.next(services, now())?.also { if (it.finishedAt == null) requests.ask(it) } ?: erasure
            }
        }
        return open.count { it.isLate(now()) }
    }

    private fun change(
        person: ActorId,
        id: ErasureId,
        how: (Erasure) -> Erasure,
    ) {
        work.asPerson(person) {
            erasures.of(person)?.takeIf { it.id == id }?.let { before ->
                val after = how(before)
                if (after != before) erasures.save(after)
            }
            Unit
        }
    }

    private fun now() = time.now().truncatedTo(ChronoUnit.MILLIS)
}
