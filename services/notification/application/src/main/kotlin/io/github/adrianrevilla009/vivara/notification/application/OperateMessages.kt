package io.github.adrianrevilla009.vivara.notification.application

import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource

/** What operators do with messages that nobody got. */
class OperateMessages(
    private val work: Work,
    private val queue: Queue,
    private val attempts: Attempts,
    private val trail: Trail,
    private val time: TimeSource,
) {
    fun failed(
        operator: Actor.Operator,
        before: MessageId?,
        limit: Int,
    ): List<Failure> {
        work.run(TenantId.PLATFORM) { trail.listed(operator) }
        return queue.failed(operator, before, limit)
    }

    fun retry(
        operator: Actor.Operator,
        id: MessageId,
    ): Outcome<Refusal, Unit> {
        val tenant = queue.tenantOf(operator, id) ?: return Outcome.failure(Refusal.NOT_FOUND)
        return work.run(tenant) {
            if (attempts.retry(id, time.now())) {
                trail.retried(tenant, operator, id)
                Outcome.success(Unit)
            } else {
                Outcome.failure(Refusal.NOT_FOUND)
            }
        }
    }
}
