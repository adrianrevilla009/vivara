package io.github.adrianrevilla009.vivara.platform.kernel.id

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class IdsTest {
    private val text = "01940f3c-8a2b-7c3d-9e4f-0123456789ab"

    @Test
    fun `tenant ids are version 7 and round-trip through text`() {
        val id = TenantId.new()
        id.value.version() shouldBe 7
        TenantId.parse(id.toString()) shouldBe id
        TenantId.parse(text).toString() shouldBe text
    }

    @Test
    fun `actor ids are version 7 and round-trip through text`() {
        val id = ActorId.new()
        id.value.version() shouldBe 7
        ActorId.parse(id.toString()) shouldBe id
        ActorId.parse(text).toString() shouldBe text
    }

    @Test
    fun `new ids are distinct`() {
        TenantId.new() shouldNotBe TenantId.new()
    }

    @Test
    fun `parsing rejects non-canonical text`() {
        listOf("", "1-2-3-4-5", "not-a-uuid", "$text ", "{$text}").forEach { bad ->
            shouldThrow<IllegalArgumentException> { TenantId.parse(bad) }
            shouldThrow<IllegalArgumentException> { ActorId.parse(bad) }
        }
    }
}
