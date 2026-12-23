package io.github.adrianrevilla009.vivara.notification.domain

import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.Base64

class SubscriptionTest {
    private val key = text(ByteArray(65).also { it[0] = 4 })
    private val secret = text(ByteArray(16))

    private fun text(bytes: ByteArray) = Base64.getUrlEncoder().encodeToString(bytes)

    private fun of(
        endpoint: String,
        key: String = this.key,
        secret: String = this.secret,
    ) = Subscription.of(endpoint, key, secret, setOf("push.example.com", "*.push.example.org"))

    @Test
    fun `the known push services are accepted`() {
        val first = of("https://push.example.com/send/abc").shouldNotBeNull()
        val other = of("https://eu.push.example.org/send/abc").shouldNotBeNull()

        first.id shouldBe of("https://push.example.com:/send/abc".replace(":/send", "/send"))?.id
        first.id shouldNotBe other.id
        first.toString() shouldBe "Subscription(${first.id})"
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "http://push.example.com/a",
            "https://push.example.com:8443/a",
            "https://push.example.com@evil.example/a",
            "https://user@push.example.com/a",
            "https://push.example.com.evil.example/a",
            "https://evilpush.example.org/a",
            "https://push.example.org/a",
            "https://vivara-rw.vivara-postgres.svc/a",
            "https://169.254.169.254/latest",
            "file:///etc/passwd",
            "push.example.com",
            "not an address",
        ],
    )
    fun `no other address is`(endpoint: String) {
        of(endpoint) shouldBe null
    }

    @Test
    fun `keys have to be keys`() {
        val endpoint = "https://push.example.com/a"

        of("$endpoint${"x".repeat(1000)}") shouldBe null
        of(endpoint, key = text(ByteArray(65))) shouldBe null
        of(endpoint, key = text(ByteArray(64).also { it[0] = 4 })) shouldBe null
        of(endpoint, key = "%") shouldBe null
        of(endpoint, secret = text(ByteArray(15))) shouldBe null
    }
}
