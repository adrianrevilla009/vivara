package io.github.adrianrevilla009.vivara.tools.imageprobe

/** Reports the runtime it was started on, then exits. */
fun main() {
    println("vivara image probe: Java ${Runtime.version().feature()}, user ${System.getProperty("user.name")}")
}
