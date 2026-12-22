package io.github.adrianrevilla009.vivara.reference.application

import io.github.adrianrevilla009.vivara.reference.domain.ItemRegistered
import java.util.UUID

/** Keeps the list of items up to date; a redelivered event changes nothing. */
class ProjectItemHandler(
    private val work: TenantWork,
    private val handled: HandledEvents,
    private val views: ItemViews,
) {
    fun handle(
        eventId: UUID,
        event: ItemRegistered,
    ) {
        work.run(event.tenantId) {
            if (handled.firstTime(event.tenantId, eventId)) {
                views.save(event.tenantId, ItemView(event.itemId, event.name.value, event.registeredAt))
            }
        }
    }
}
