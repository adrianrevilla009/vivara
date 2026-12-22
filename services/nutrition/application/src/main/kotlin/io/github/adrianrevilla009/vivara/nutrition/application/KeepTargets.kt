package io.github.adrianrevilla009.vivara.nutrition.application

import io.github.adrianrevilla009.vivara.nutrition.domain.DailyGoal
import io.github.adrianrevilla009.vivara.nutrition.domain.Target
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Instant
import java.time.LocalDate

/** The targets of the person in the transaction. */
interface Targets {
    /** The one that holds on [date]. */
    fun on(date: LocalDate): Target?

    /** Replaces what began on [from]; null removes it. Returns the new revision, or null when nothing was there. */
    fun put(
        from: LocalDate,
        goal: DailyGoal?,
    ): Long?
}

data class TargetChanged(
    val tenant: TenantId,
    val person: ActorId,
    val from: LocalDate,
    /** Null when it was removed. */
    val goal: DailyGoal?,
    val revision: Long,
    val at: Instant,
)

fun interface TargetEvents {
    fun changed(target: TargetChanged)
}

/** What somebody wants to eat each day. Setting the same target again changes nothing, so no key is needed. */
class KeepTargets(
    private val work: Work,
    private val targets: Targets,
    private val consents: Consents,
    private val events: TargetEvents,
    private val time: TimeSource,
) {
    fun set(
        context: RequestContext,
        target: Target,
    ): Outcome<Refusal, Unit> =
        work.within(context) {
            if (consents.allowKeeping()) {
                put(context, target.from, target.goal)
            } else {
                Outcome.failure(Refusal.NO_CONSENT)
            }
        }

    /** The one before holds again. Allowed without the consent too. */
    fun remove(
        context: RequestContext,
        from: LocalDate,
    ): Outcome<Refusal, Unit> = work.within(context) { put(context, from, null) }

    private fun put(
        context: RequestContext,
        from: LocalDate,
        goal: DailyGoal?,
    ): Outcome<Refusal, Unit> {
        val revision = targets.put(from, goal)
        return if (revision == null) {
            Outcome.failure(Refusal.NOT_FOUND)
        } else {
            events.changed(TargetChanged(context.tenantId, context.person, from, goal, revision, time.now()))
            Outcome.success(Unit)
        }
    }
}
