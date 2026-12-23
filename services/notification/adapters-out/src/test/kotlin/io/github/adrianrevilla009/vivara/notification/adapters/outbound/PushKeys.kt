package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import java.util.Base64

/** A key pair for the tests, made when they run: nothing that looks like a secret is stored. */
internal object PushKeys {
    val pair = Curve.pair()
    val properties =
        PushProperties(
            publicKey = Base64.getUrlEncoder().withoutPadding().encodeToString(Curve.bytes(pair.public)),
            privateKey = Base64.getEncoder().encodeToString(pair.private.encoded),
            contact = "https://app.test",
            hosts = setOf("push.example.com"),
        )
}
