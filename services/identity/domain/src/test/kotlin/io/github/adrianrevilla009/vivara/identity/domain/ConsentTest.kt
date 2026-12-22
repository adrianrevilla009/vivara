package io.github.adrianrevilla009.vivara.identity.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

class ConsentTest {
    private fun consent(
        granted: Boolean,
        version: Int,
    ) = Consent(
        Purpose.HEALTH_DATA,
        Decision(
            DecisionId(UuidV7.generate()),
            ActorId.new(),
            Purpose.HEALTH_DATA,
            TextVersion(version),
            granted,
            Instant.EPOCH,
        ),
    )

    @Test
    fun `only a yes to the current text is in force`() {
        Consent(Purpose.HEALTH_DATA, null).isInForce shouldBe false
        consent(granted = true, version = 1).isInForce shouldBe true
        consent(granted = true, version = 2).isInForce shouldBe false
        consent(granted = false, version = 1).isInForce shouldBe false
    }

    @Test
    fun `the same decision again adds nothing, a yes to another text does`() {
        Consent(Purpose.HEALTH_DATA, null).isAlready(granted = false, TextVersion(1)) shouldBe false
        consent(granted = true, version = 1).isAlready(granted = true, TextVersion(1)) shouldBe true
        consent(granted = true, version = 1).isAlready(granted = true, TextVersion(2)) shouldBe false
        consent(granted = true, version = 1).isAlready(granted = false, TextVersion(1)) shouldBe false
        consent(granted = false, version = 1).isAlready(granted = false, TextVersion(2)) shouldBe true
    }

    @Test
    fun `versions start at one`() {
        shouldThrow<IllegalArgumentException> { TextVersion(0) }
    }
}
