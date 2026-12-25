package io.github.adrianrevilla009.vivara.reference.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

class ItemTest {
    @Test
    fun `a name is trimmed and keeps up to 120 characters`() {
        ItemName.of("  Mat  ").getOrNull().toString() shouldBe "Mat"
        ItemName
            .of("x".repeat(120))
            .getOrNull()
            ?.value
            ?.length shouldBe 120
        ItemName.of("🧘".repeat(120)).getOrNull()?.value shouldBe "🧘".repeat(120)
    }

    @Test
    fun `bad names say why`() {
        ItemName.of("   ") shouldBe Outcome.failure(InvalidItemName.BLANK)
        ItemName.of("x".repeat(121)) shouldBe Outcome.failure(InvalidItemName.TOO_LONG)
        ItemName.of("x".repeat(120) + " ") shouldBe Outcome.failure(InvalidItemName.TOO_LONG)
        ItemName.of("a\u0000b") shouldBe Outcome.failure(InvalidItemName.CONTROL_CHARACTER)
        ItemName.of("\u000Ca") shouldBe Outcome.failure(InvalidItemName.CONTROL_CHARACTER)
    }

    @Test
    fun `an item announces its registration`() {
        val name = ItemName.of("Mat").getOrNull().shouldNotBeNull()
        val item = Item(ItemId(UuidV7.generate()), TenantId.new(), name, Instant.EPOCH)

        item.registered() shouldBe ItemRegistered(item.id, item.tenantId, item.name, item.registeredAt)
    }

    @Test
    fun `an id has one text form`() {
        val id = ItemId(UuidV7.generate())

        ItemId.parse(id.toString()) shouldBe id
        shouldThrow<IllegalArgumentException> { ItemId.parse("7") }
    }
}
