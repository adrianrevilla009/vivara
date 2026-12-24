package io.github.adrianrevilla009.vivara.videosessions.bootstrap

import io.github.adrianrevilla009.vivara.platform.testing.architecture.HexagonalArchitecture
import org.junit.jupiter.api.Test

class ArchitectureTest {
    @Test
    fun `dependencies point inward`() {
        HexagonalArchitecture.check("io.github.adrianrevilla009.vivara.videosessions")
    }
}
