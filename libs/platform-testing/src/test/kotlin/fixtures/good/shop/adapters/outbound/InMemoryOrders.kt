@file:Suppress("unused")

package fixtures.good.shop.adapters.outbound

import fixtures.good.shop.application.Orders
import fixtures.good.shop.domain.Order

class InMemoryOrders : Orders {
    val saved = mutableListOf<Order>()

    override fun save(order: Order) {
        saved += order
    }
}
