package io.github.adrianrevilla009.vivara.platform.errors

import io.github.adrianrevilla009.vivara.platform.testing.architecture.SharedLibraryRules
import org.junit.jupiter.api.Test

class ArchitectureTest {
    @Test
    fun `platform-errors uses only itself, the kernel and third-party code`() =
        SharedLibraryRules.check("io.github.adrianrevilla009.vivara.platform.errors")
}
