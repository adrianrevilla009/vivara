package io.github.adrianrevilla009.vivara.reference.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.reference.application.ItemView
import io.github.adrianrevilla009.vivara.reference.application.ItemViews
import io.github.adrianrevilla009.vivara.reference.domain.ItemId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

@Repository
class JdbcItemViews(
    private val jdbc: JdbcClient,
) : ItemViews {
    override fun save(
        tenant: TenantId,
        view: ItemView,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO item_view (tenant_id, id, name, registered_at) VALUES (?, ?, ?, ?)
                ON CONFLICT (tenant_id, id) DO UPDATE SET name = excluded.name, registered_at = excluded.registered_at
                """.trimIndent(),
            ).params(tenant.value, view.id.value, view.name, view.registeredAt.atOffset(ZoneOffset.UTC))
            .update()
    }

    // Ids are UUIDv7, so their order is the order of creation.
    override fun newest(
        after: ItemId?,
        limit: PageSize,
    ): List<ItemView> =
        jdbc
            .sql(
                """
                SELECT id, name, registered_at FROM item_view
                WHERE cast(:after AS uuid) IS NULL OR id < :after
                ORDER BY id DESC LIMIT :limit
                """.trimIndent(),
            ).param("after", after?.value)
            .param("limit", limit.value)
            .query { row, _ -> row.toView() }
            .list()

    private fun ResultSet.toView() =
        ItemView(
            id = ItemId(getObject("id", UUID::class.java)),
            name = getString("name"),
            registeredAt = getObject("registered_at", OffsetDateTime::class.java).toInstant(),
        )
}
