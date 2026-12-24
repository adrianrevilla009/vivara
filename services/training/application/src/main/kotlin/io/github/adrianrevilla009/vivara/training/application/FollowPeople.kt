package io.github.adrianrevilla009.vivara.training.application

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.time.Instant

/** What other services say about people. The newest word counts, whatever the order. */
class FollowPeople(
    private val work: Work,
    private val consents: Consents,
    private val members: Members,
    private val assignments: Assignments,
    private val visibility: Visibility,
) {
    /**
     * Without the consent nothing more is written, and nobody else sees a result. The person still reads their own.
     * Who agrees again later, maybe only for the diary, is not on leaderboards before they choose it again.
     */
    fun consent(
        person: ActorId,
        version: Int?,
        at: Instant,
    ) = work.asPerson(person) {
        if (consents.record(person, version, at) && version == null) visibility.change(person, null)
    }

    /** Whoever leaves has no programs any more, and is on no leaderboard. */
    fun member(
        tenant: TenantId,
        person: ActorId,
        here: Boolean,
        at: Instant,
    ) = work.run(tenant, person) {
        if (members.note(person, here, at) && !here) {
            assignments.of(person).forEach { assignments.remove(it.id) }
            visibility.change(person, null)
        }
    }
}
