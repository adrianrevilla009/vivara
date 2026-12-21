@file:Suppress("unused")

package fixtures.good.shop.domain

/** A well-formed service: every dependency points inward. */
data class Order(
    val id: String,
)
