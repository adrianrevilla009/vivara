package io.github.adrianrevilla009.vivara.audit.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

class AuditEntryTest {
    private fun entry(
        actor: String = "someone",
        action: String = "member.removed",
        target: Target = Target("member", "m-1"),
    ) = AuditEntry(
        EntryId(UuidV7.generate()),
        TenantId.PLATFORM,
        Category.CHANGE,
        RecordedActor(ActorType.USER, actor),
        action,
        target,
        emptyMap(),
        Instant.EPOCH,
    )

    @Test
    fun `an entry names its actor, action and target`() {
        entry().action shouldBe "member.removed"

        listOf<() -> AuditEntry>(
            { entry(actor = " ") },
            { entry(action = "") },
            { entry(target = Target("", "m-1")) },
            { entry(target = Target("member", "")) },
        ).forEach { shouldThrow<IllegalArgumentException> { it() } }
    }

    @Test
    fun `ids are canonical uuids`() {
        val id = UuidV7.generate()

        EntryId.parse("$id").toString() shouldBe "$id"
        shouldThrow<IllegalArgumentException> { EntryId.parse("7") }
    }
}
