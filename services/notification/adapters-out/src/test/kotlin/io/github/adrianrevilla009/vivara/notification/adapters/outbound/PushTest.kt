package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.notification.application.Delivery
import io.github.adrianrevilla009.vivara.notification.domain.BookingId
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.ClassFacts
import io.github.adrianrevilla009.vivara.notification.domain.Kind
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.notification.domain.Subscription
import io.github.adrianrevilla009.vivara.notification.domain.Text
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import java.io.IOException
import java.math.BigInteger
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.KeyFactory
import java.security.KeyPair
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECPrivateKeySpec
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

class PushTest {
    private val start = Instant.parse("2026-06-10T16:00:00Z")
    private val time = SteppableTimeSource(start - Duration.ofHours(1))
    private val http = mockk<HttpClient>()
    private val push = WebPush(PushKeys.properties, http, time)
    private val requests = mutableListOf<HttpRequest>()
    private val subscription = subscription(PushKeys.properties.publicKey, "AAAAAAAAAAAAAAAAAAAAAA")
    private val message =
        Message(
            MessageId(UuidV7.generate()),
            Reader(TenantId.new(), ActorId.new()),
            BookingId(UuidV7.generate()),
            Kind.REMINDER,
            Channel.PUSH,
            ClassFacts("Yoga", "Centro", ZoneOffset.UTC, start),
            start,
        )

    private fun bytes(text: String) = Base64.getUrlDecoder().decode(text)

    private fun subscription(
        key: String,
        secret: String,
    ) = checkNotNull(Subscription.of("https://push.example.com/abc", key, secret, setOf("push.example.com")))

    private fun answering(status: Int): Delivery {
        val answer = mockk<HttpResponse<Void>> { every { statusCode() } returns status }
        every { http.send(capture(requests), any<HttpResponse.BodyHandler<Void>>()) } returns answer
        return push.send(subscription, message, Text("Reminder", "Yoga"))
    }

    @Test
    fun `the example of RFC 8291 comes out byte for byte`() {
        val browser =
            subscription(
                "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4",
                "BTBZMqHH6r4Tts7J_aSIgg",
            )
        val public =
            Curve.point(
                bytes("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8"),
            )
        val number = BigInteger(1, bytes("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw"))
        val private =
            KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(number, (public as ECPublicKey).params))

        val sealed =
            PushEncryption.encrypt(
                "When I grow up, I want to be a watermelon".toByteArray(),
                browser,
                KeyPair(public, private),
                bytes("DGv6ra1nlYgDCS1FRnbzlw"),
            )

        Base64.getUrlEncoder().withoutPadding().encodeToString(sealed) shouldBe
            "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8w" +
            "EqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN"
    }

    @Test
    fun `the push service learns who writes, for how long, and nothing else`() {
        answering(201) shouldBe Delivery.Done

        val headers = requests.single().headers()
        headers.firstValue("TTL").get() shouldBe "3600"
        headers.firstValue("Urgency").get() shouldBe "high"
        headers.firstValue("Topic").get().length shouldBe 32
        val (token, key) =
            checkNotNull(Regex("vapid t=(.+), k=(.+)").matchEntire(headers.firstValue("Authorization").get()))
                .destructured
        key shouldBe PushKeys.properties.publicKey
        val (head, body, signature) = token.split('.')
        val verifier = Signature.getInstance("SHA256withECDSAinP1363Format")
        verifier.initVerify(PushKeys.pair.public)
        verifier.update("$head.$body".toByteArray())
        verifier.verify(bytes(signature)) shouldBe true
        val expires = (time.now() + Duration.ofHours(12)).epochSecond
        bytes(body).decodeToString() shouldBe
            """{"aud":"https://push.example.com","exp":$expires,"sub":"https://app.test"}"""
        PushKeys.properties.toString() shouldNotContain PushKeys.properties.privateKey
    }

    @Test
    fun `answers decide whether to try again`() {
        answering(404) shouldBe Delivery.Gone
        answering(410) shouldBe Delivery.Gone
        answering(302) shouldBe Delivery.Failed("push service: HTTP 302")
        answering(429) shouldBe Delivery.Failed("push service: HTTP 429")
        every { http.send(any(), any<HttpResponse.BodyHandler<Void>>()) } throws IOException("push.example.com/abc")
        push.send(subscription, message, Text("a", "b")) shouldBe Delivery.Failed("push service: IOException")
    }

    @Test
    fun `a key off the curve makes the subscription useless, not the service`() {
        val wrong = Base64.getUrlEncoder().encodeToString(ByteArray(65) { 4 })

        push.send(subscription(wrong, "AAAAAAAAAAAAAAAAAAAAAA"), message, Text("a", "b")) shouldBe Delivery.Gone
    }
}
