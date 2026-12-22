package io.github.adrianrevilla009.vivara.platform.idempotency

import io.github.adrianrevilla009.vivara.platform.testing.architecture.SharedLibraryRules
import org.junit.jupiter.api.Test

class ArchitectureTest {
    @Test
    fun `the library depends only on itself, the kernel and third-party code`() {
        SharedLibraryRules.check("io.github.adrianrevilla009.vivara.platform.idempotency")
    }
}
