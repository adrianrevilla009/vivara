package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.notification.domain.Subscription
import java.math.BigInteger
import java.net.URI
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.time.Instant
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val COORDINATE = 32
private const val UNCOMPRESSED: Byte = 4
private val urlSafe = Base64.getUrlEncoder().withoutPadding()

/** The curve P-256, with its points as web push writes them: 4, then both coordinates. */
internal object Curve {
    private val spec = ECGenParameterSpec("secp256r1")
    private val parameters: ECParameterSpec =
        AlgorithmParameters
            .getInstance("EC")
            .apply {
                init(spec)
            }.getParameterSpec(ECParameterSpec::class.java)

    fun pair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(spec) }.generateKeyPair()

    fun point(bytes: ByteArray): PublicKey {
        val x = BigInteger(1, bytes.copyOfRange(1, 1 + COORDINATE))
        val y = BigInteger(1, bytes.copyOfRange(1 + COORDINATE, 1 + 2 * COORDINATE))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), parameters))
    }

    fun bytes(key: PublicKey): ByteArray {
        val point = (key as ECPublicKey).w
        return byteArrayOf(UNCOMPRESSED) + padded(point.affineX) + padded(point.affineY)
    }

    private fun padded(number: BigInteger): ByteArray {
        val bytes = number.toByteArray().takeLast(COORDINATE).toByteArray()
        return ByteArray(COORDINATE - bytes.size) + bytes
    }
}

/** Encrypts for one browser (RFC 8291); the push service in between cannot read it. */
internal object PushEncryption {
    private const val SALT = 16
    private const val KEY = 16
    private const val NONCE = 12
    private const val TAG_BITS = 128
    private const val RECORD = 4096
    private const val LAST_RECORD: Byte = 2
    private val random = SecureRandom()

    fun encrypt(
        text: ByteArray,
        subscription: Subscription,
        ours: KeyPair = Curve.pair(),
        salt: ByteArray = ByteArray(SALT).also(random::nextBytes),
    ): ByteArray {
        val public = Curve.bytes(ours.public)
        val shared =
            KeyAgreement.getInstance("ECDH").run {
                init(ours.private)
                doPhase(Curve.point(subscription.key), true)
                generateSecret()
            }
        val info = "WebPush: info".toByteArray() + 0 + subscription.key + public
        val material = expand(hmac(subscription.secret, shared), info)
        val base = hmac(salt, material)
        val key = expand(base, "Content-Encoding: aes128gcm".toByteArray() + 0).copyOf(KEY)
        val nonce = expand(base, "Content-Encoding: nonce".toByteArray() + 0).copyOf(NONCE)
        val sealed =
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
                doFinal(text + LAST_RECORD)
            }
        val head = ByteBuffer.allocate(Int.SIZE_BYTES + 1).putInt(RECORD).put(public.size.toByte())
        return salt + head.array() + public + sealed
    }

    /** One step of HKDF (RFC 5869) is enough: nothing here needs more than 32 bytes. */
    private fun expand(
        key: ByteArray,
        info: ByteArray,
    ) = hmac(key, info + 1)

    private fun hmac(
        key: ByteArray,
        data: ByteArray,
    ): ByteArray = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, algorithm)) }.doFinal(data)
}

/** Tells push services who writes (VAPID, RFC 8292), so that nobody else can use a subscription. */
internal class PushIdentity(
    private val properties: PushProperties,
) {
    private val key: PrivateKey =
        KeyFactory
            .getInstance("EC")
            .generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(properties.privateKey)))

    fun authorization(
        endpoint: URI,
        now: Instant,
    ): String {
        val head = part("""{"typ":"JWT","alg":"ES256"}""")
        val expires = (now + VALID_FOR).epochSecond
        val body =
            part("""{"aud":"https://${endpoint.host}","exp":$expires,"sub":"${properties.contact}"}""")
        val signature =
            Signature.getInstance("SHA256withECDSAinP1363Format").run {
                initSign(key)
                update("$head.$body".toByteArray())
                urlSafe.encodeToString(sign())
            }
        return "vapid t=$head.$body.$signature, k=${properties.publicKey}"
    }

    private fun part(json: String) = urlSafe.encodeToString(json.toByteArray())

    private companion object {
        /** RFC 8292 allows a day at most. */
        val VALID_FOR: Duration = Duration.ofHours(12)
    }
}
