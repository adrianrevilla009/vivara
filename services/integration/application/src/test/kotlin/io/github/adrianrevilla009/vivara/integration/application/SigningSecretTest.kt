package io.github.adrianrevilla009.vivara.integration.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import java.time.Instant

class SigningSecretTest {
    @Test
    fun `a message is signed as Standard Webhooks says`() {
        // The example of the specification: https://github.com/standard-webhooks/standard-webhooks
        val secret = SigningSecret("whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw")
        secret.sign(
            "msg_p5jXN8AQM9LWM0D4loKWxJek",
            Instant.ofEpochSecond(1_614_265_330),
            """{"test": 2432232314}""",
        ) shouldBe "v1,g0hM9SsE+OTPJTGt/tmIKtSyZlE3uFJELVlNIOLJ1OE="

        "$secret" shouldNotContain "whsec"
        SigningSecret.generate().value shouldNotBe SigningSecret.generate().value
        shouldThrow<IllegalArgumentException> { SigningSecret("whsec_") }
        shouldThrow<IllegalArgumentException> { SigningSecret("password") }
    }
}
