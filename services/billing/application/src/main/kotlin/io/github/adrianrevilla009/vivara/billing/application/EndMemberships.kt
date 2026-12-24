package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId

/** Whoever deletes their account pays for nothing any more, not even to the end of the month. */
class EndMemberships(
    private val work: Work,
    private val accounts: Accounts,
    private val memberships: Memberships,
    private val changes: Changes,
) {
    fun of(
        tenant: TenantId,
        person: ActorId,
    ) {
        work.withProvider(tenant) {
            val account = accounts.current()?.ref
            memberships.of(person).filter { it.subscription.status != SubscriptionStatus.ENDED }.forEach {
                changes.stop(account, it.subscription.ref)
                memberships.save(it.copy(subscription = it.subscription.copy(status = SubscriptionStatus.ENDED)))
            }
        }
    }
}
