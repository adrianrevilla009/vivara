@file:Suppress("unused")

package fixtures.lib.root.platform.coupled

/** Breaks the rule: a shared library that uses another non-kernel library. */
class Coupled(
    val util: fixtures.lib.root.platform.other.Util,
)
