package io.github.adrianrevilla009.vivara.integration.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration
import java.time.Instant
import java.util.UUID

class IntegrationTest {
    private val now = Instant.parse("2026-01-12T10:00:00Z")
    private val webhook =
        Webhook(WebhookId(UUID.randomUUID()), Address.parse("https://example.com/a?b=c"), setOf(Topic.MEMBER), now)
    private val delivery =
        Delivery(
            DeliveryId(UUID.randomUUID()),
            webhook.id,
            News(UUID.randomUUID(), Topic.MEMBER, "{}", emptySet()),
            now,
            now,
        )

    @Test
    fun `a delivery is tried seven times in a bit more than a day, and then again on demand`() {
        var last = delivery
        val pauses = mutableListOf<Duration>()
        repeat(6) {
            last =
                last.copy(attempts = last.attempts + 1).failed("HTTP 500", last.nextAt).also { next ->
                    next.state shouldBe DeliveryState.PENDING
                    pauses += Duration.between(last.nextAt, next.nextAt)
                }
        }
        pauses.map { it.toMinutes() } shouldBe listOf(1, 5, 30, 120, 360, 960)

        val failed = last.copy(attempts = 7).failed("no connection", now)
        listOf(failed.state, failed.outcome) shouldBe listOf(DeliveryState.FAILED, "no connection")
        val again = failed.again(now + Duration.ofDays(2))
        listOf(again.state, again.attempts, again.nextAt) shouldBe
            listOf(DeliveryState.PENDING, 0, now + Duration.ofDays(2))
        delivery.arrived("HTTP 204").state shouldBe DeliveryState.ARRIVED
    }

    @Test
    fun `a webhook that fails for three days is switched off, and one success makes it healthy`() {
        val failing = webhook.failed(now)
        listOf(failing.isOff, failing.failingSince) shouldBe listOf(false, now)
        failing.failed(now + Duration.ofDays(3) - Duration.ofMillis(1)).isOff shouldBe false
        val off = failing.failed(now + Duration.ofDays(3))
        listOf(off.isOff, off.failingSince) shouldBe listOf(true, now)
        off.failed(now).isOff shouldBe true
        failing.arrived() shouldBe webhook
        off.switchedOn() shouldBe webhook
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["ftp://example.com", "example.com", "https:///a", "https://me:word@example.com", "https://a.com/#b"],
    )
    fun `an address that cannot be called is refused`(text: String) {
        shouldThrow<IllegalArgumentException> { Address.parse(text) }
    }

    @Test
    fun `keys have a name and open something`() {
        val key = ApiKey(ApiKeyId(UUID.randomUUID()), KeyName("Website"), setOf(Grant.MEMBERS_READ), now)
        shouldThrow<IllegalArgumentException> { key.copy(grants = emptySet()) }
        listOf(" ", "a".repeat(81), "a\nb").forEach { shouldThrow<IllegalArgumentException> { KeyName(it) } }
        shouldThrow<IllegalArgumentException> { webhook.copy(topics = emptySet()) }
        shouldThrow<IllegalArgumentException> { Address.parse("https://example.com/" + "a".repeat(500)) }
        "${webhook.address}" shouldBe "https://example.com/a?b=c"
        "${KeyName("a".repeat(80))}" shouldBe "a".repeat(80)
        val longest = "https://example.com/".padEnd(500, 'a')
        "${Address.parse(longest)}" shouldBe longest
    }

    @Test
    fun `a key can be allowed nothing that belongs to one person`() {
        Grant.entries.map { it.permission.value } shouldBe
            listOf("members:read", "classes:manage", "bookings:manage", "credits:manage")
    }
}
