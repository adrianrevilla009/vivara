package io.github.adrianrevilla009.vivara.identity.application

import io.github.adrianrevilla009.vivara.identity.domain.Consent
import io.github.adrianrevilla009.vivara.identity.domain.Decision
import io.github.adrianrevilla009.vivara.identity.domain.DecisionId
import io.github.adrianrevilla009.vivara.identity.domain.Erasure
import io.github.adrianrevilla009.vivara.identity.domain.Purpose
import io.github.adrianrevilla009.vivara.identity.domain.TextVersion
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.temporal.ChronoUnit

/** Runs work in one transaction that sees the rows of one person only. */
interface Work {
    fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T

    /** Every erasure that is not finished, whoever it is about. */
    fun openErasures(): List<Erasure>
}

/** People who have used the app. Only their id is kept: name and address stay in Keycloak. */
fun interface People {
    /** True the first time. Other work on the same person waits until this transaction ends. */
    fun arrive(person: ActorId): Boolean
}

interface Decisions {
    fun add(decision: Decision)

    /** The last one for each purpose that has any. */
    fun latest(person: ActorId): List<Decision>
}

/** Facts for the rest of the system. */
interface PeopleEvents {
    fun registered(person: ActorId)

    fun decided(decision: Decision)
}

enum class Refusal {
    /** The text was replaced; the person has to see the current one first. */
    OUTDATED_TEXT,

    /** The person deletes their account; a token of theirs may be valid for some minutes yet. */
    ERASED,
}

/** Registers people when they first show up and keeps what they agreed to. */
class ManagePeople(
    private val work: Work,
    private val people: People,
    private val decisions: Decisions,
    private val erasures: Erasures,
    private val events: PeopleEvents,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Safe to call on every visit. */
    fun arrive(person: ActorId): Outcome<Refusal, List<Consent>> =
        unlessErased(person) {
            register(person)
            Outcome.success(consents(person))
        }

    /** A yes has to be to the current text; a withdrawal may name an older one, but none that never existed. */
    fun decide(
        person: ActorId,
        purpose: Purpose,
        version: TextVersion,
        granted: Boolean,
    ): Outcome<Refusal, Unit> =
        if (version.value > purpose.currentVersion.value || (granted && version != purpose.currentVersion)) {
            Outcome.failure(Refusal.OUTDATED_TEXT)
        } else {
            unlessErased(person) {
                register(person)
                if (!consents(person).single { it.purpose == purpose }.isAlready(granted, version)) {
                    val now = time.now().truncatedTo(ChronoUnit.MILLIS)
                    val decision = Decision(DecisionId(ids.next()), person, purpose, version, granted, now)
                    decisions.add(decision)
                    events.decided(decision)
                }
                Outcome.success(Unit)
            }
        }

    private fun <T> unlessErased(
        person: ActorId,
        command: () -> Outcome<Refusal, T>,
    ): Outcome<Refusal, T> =
        work.asPerson(person) {
            if (erasures.of(person) != null) Outcome.failure(Refusal.ERASED) else command()
        }

    private fun register(person: ActorId) {
        if (people.arrive(person)) events.registered(person)
    }

    private fun consents(person: ActorId): List<Consent> {
        val latest = decisions.latest(person).associateBy { it.purpose }
        return Purpose.entries.map { Consent(it, latest[it]) }
    }
}
