@file:Suppress("unused")

package fixtures.good.shop.application

import fixtures.good.shop.domain.Order

interface Orders {
    fun save(order: Order)
}

class PlaceOrder(
    private val orders: Orders,
) {
    fun place(id: String) = orders.save(Order(id))
}
