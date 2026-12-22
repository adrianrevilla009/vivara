package io.github.adrianrevilla009.vivara.reference.application

import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.reference.domain.Item
import io.github.adrianrevilla009.vivara.reference.domain.ItemId
import java.util.Optional

class ItemQueries(
    private val work: TenantWork,
    private val items: Items,
    private val views: ItemViews,
) {
    /** Reads the aggregate, so a new item is found at once. */
    fun find(
        context: RequestContext,
        id: ItemId,
    ): Item? = work.run(context.tenantId) { Optional.ofNullable(items.find(id)) }.orElse(null)

    /** Reads the projection, newest first; the cursor is the last id of the page. */
    fun newest(
        context: RequestContext,
        after: ItemId?,
        size: PageSize,
    ): Page<ItemView> {
        val views = work.run(context.tenantId) { views.newest(after, size) }
        val last = views.lastOrNull()?.takeIf { views.size == size.value }
        return Page(views, last?.let { Cursor(it.id.toString()) })
    }
}
