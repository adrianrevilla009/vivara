@file:Suppress("unused")

package fixtures.inleak.shop.adapters.inbound

class OrderController(
    val repository: fixtures.inleak.shop.adapters.outbound.JdbcOrders,
)
