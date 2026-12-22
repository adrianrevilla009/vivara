package io.github.adrianrevilla009.vivara.tools.imageprobe

import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream

class ImageProbeTest {
    @Test
    fun `reports the runtime it runs on`() {
        val original = System.out
        val captured = ByteArrayOutputStream()
        System.setOut(PrintStream(captured, true))
        try {
            main()
        } finally {
            System.setOut(original)
        }

        captured.toString() shouldStartWith "vivara image probe: Java ${Runtime.version().feature()}"
    }
}
