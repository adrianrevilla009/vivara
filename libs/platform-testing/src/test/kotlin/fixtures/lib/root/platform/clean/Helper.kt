@file:Suppress("unused")

package fixtures.lib.root.platform.clean

/** A shared-library class that uses only the kernel and the JDK. */
class Helper(
    val id: fixtures.lib.root.platform.kernel.Id,
    val names: List<String>,
)
