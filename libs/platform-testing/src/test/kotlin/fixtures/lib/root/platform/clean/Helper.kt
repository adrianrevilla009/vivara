@file:Suppress("unused")

package fixtures.lib.root.platform.clean

/** A shared-library class that only uses other platform code. */
class Helper(
    val other: fixtures.lib.root.platform.other.Util,
)
