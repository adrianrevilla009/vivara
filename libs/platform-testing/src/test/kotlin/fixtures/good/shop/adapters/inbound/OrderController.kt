@file:Suppress("unused")

package fixtures.good.shop.adapters.inbound

import fixtures.good.shop.application.PlaceOrder

class OrderController(
    private val placeOrder: PlaceOrder,
) {
    fun post(id: String) = placeOrder.place(id)
}
