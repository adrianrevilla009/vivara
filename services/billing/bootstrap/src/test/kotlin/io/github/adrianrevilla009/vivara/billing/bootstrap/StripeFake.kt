package io.github.adrianrevilla009.vivara.billing.bootstrap

import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.MountableFile
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The stand-in for Stripe of the local cluster (`deploy/components/stripe-fake`). It does not
 * call this service: tests carry its messages themselves, as often and in the order they like.
 */
class StripeFake : AutoCloseable {
    private val container =
        GenericContainer("node:22-alpine")
            .withCopyFileToContainer(MountableFile.forHostPath(SCRIPT), "/stripe.mjs")
            .withCommand("node", "/stripe.mjs")
            .withExposedPorts(PORT)
            .waitingFor(Wait.forHttp("/health"))
            .apply { start() }
    private val http = HttpClient.newHttpClient()

    val url = "http://${container.host}:${container.getMappedPort(PORT)}"

    private fun send(
        method: String,
        path: String,
    ): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("$url$path")).method(method, BodyPublishers.noBody())
        return http.send(request.build(), BodyHandlers.ofString())
    }

    /** Presses the button on a page and says where that leads. The page itself names an address of the cluster. */
    fun press(page: String): String {
        val answer = send("POST", URI(page).path)
        check(answer.statusCode() == SEE_OTHER) { answer.body() }
        return answer.headers().firstValue("Location").get()
    }

    /** Does what nobody can do at Stripe, such as letting a month pass. */
    fun control(action: String) {
        val answer = send("POST", "/_test/$action")
        check(answer.statusCode() == OK) { answer.body() }
    }

    fun events(): List<JsonNode> = JsonMapper().readTree(send("GET", "/_test/events").body()).values().toList()

    override fun close() = container.close()

    companion object {
        const val PLATFORM_SECRET = "whsec_platform"
        const val ACCOUNTS_SECRET = "whsec_accounts"
        private const val SCRIPT = "../../../deploy/components/stripe-fake/manifests/stripe.mjs"
        private const val PORT = 8080
        private const val OK = 200
        private const val SEE_OTHER = 303

        /** The header of a message, as Stripe documents it. */
        fun sign(
            payload: String,
            secret: String,
            at: Long = System.currentTimeMillis() / 1000,
        ): String {
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }
            val hash = mac.doFinal("$at.$payload".toByteArray()).joinToString("") { "%02x".format(it) }
            return "t=$at,v1=$hash"
        }
    }
}
