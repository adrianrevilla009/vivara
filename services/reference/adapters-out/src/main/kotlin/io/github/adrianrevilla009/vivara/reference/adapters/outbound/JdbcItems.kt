package io.github.adrianrevilla009.vivara.reference.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.reference.application.Items
import io.github.adrianrevilla009.vivara.reference.domain.Item
import io.github.adrianrevilla009.vivara.reference.domain.ItemId
import io.github.adrianrevilla009.vivara.reference.domain.ItemName
import org.springframework.data.annotation.Id
import org.springframework.data.jdbc.core.JdbcAggregateOperations
import org.springframework.data.relational.core.mapping.Table
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

@Table("item")
data class ItemRow(
    @Id val id: UUID,
    val tenantId: UUID,
    val name: String,
    val registeredAt: Instant,
)

private fun Item.toRow() = ItemRow(id.value, tenantId.value, name.value, registeredAt)

private fun ItemRow.toItem(): Item {
    val name = ItemName.of(name)
    check(name is Outcome.Success) { "Item $id is stored with an invalid name" }
    return Item(ItemId(id), TenantId(tenantId), name.value, registeredAt)
}

/** Row-level security limits every statement to the tenant of the transaction. */
@Repository
class JdbcItems(
    private val rows: JdbcAggregateOperations,
) : Items {
    override fun add(item: Item) {
        rows.insert(item.toRow())
    }

    override fun find(id: ItemId): Item? = rows.findById(id.value, ItemRow::class.java)?.toItem()
}
