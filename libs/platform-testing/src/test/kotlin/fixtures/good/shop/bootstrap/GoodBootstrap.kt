@file:Suppress("unused")

package fixtures.good.shop.bootstrap

import fixtures.good.shop.adapters.inbound.OrderController
import fixtures.good.shop.adapters.outbound.InMemoryOrders
import fixtures.good.shop.application.PlaceOrder

fun wire(): OrderController = OrderController(PlaceOrder(InMemoryOrders()))
