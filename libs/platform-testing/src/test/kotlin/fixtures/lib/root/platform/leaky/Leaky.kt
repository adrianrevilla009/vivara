@file:Suppress("unused")

package fixtures.lib.root.platform.leaky

/** Breaks the rule: a shared library that knows a product concept. */
class Leaky(
    val booking: fixtures.lib.root.booking.Booking,
)
