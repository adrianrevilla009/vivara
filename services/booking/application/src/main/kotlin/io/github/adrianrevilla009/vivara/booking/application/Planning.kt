package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext

/** The stores planning needs. */
class Plans(
    val places: Places,
    val types: ClassTypes,
    val weekly: WeeklyClasses,
    val sessions: Sessions,
    val policies: Policies,
)

/** Lets one change of the plan happen at a time, by those who may. */
class Planning(
    private val work: Work,
    private val log: CommandLog,
    private val places: Places,
) {
    fun once(
        context: RequestContext,
        key: IdempotencyKey,
        vararg request: String,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String> =
        change(context) {
            @Suppress("SpreadOperator") // a handful of words
            log.once(context.tenantId, key, Fingerprint.of(context.actor, *request), command)
        }

    fun <T : Any> change(
        context: RequestContext,
        command: () -> Outcome<Refusal, T>,
    ): Outcome<Refusal, T> =
        context.ifMay(CLASSES_MANAGE) {
            work.run(context.tenantId) {
                places.lockPlanning(context.tenantId)
                command()
            }
        }
}
