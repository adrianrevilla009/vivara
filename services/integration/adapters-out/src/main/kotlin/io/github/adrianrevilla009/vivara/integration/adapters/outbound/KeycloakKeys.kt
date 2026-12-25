package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import io.github.adrianrevilla009.vivara.integration.application.KeyAccounts
import io.github.adrianrevilla009.vivara.integration.application.clientId
import io.github.adrianrevilla009.vivara.integration.domain.ApiKey
import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.body
import java.net.http.HttpClient
import java.time.Duration
import java.time.Instant

@ConfigurationProperties("vivara.accounts")
data class AccountsProperties(
    /** Address of Keycloak inside the cluster. */
    val url: String,
    val realm: String,
    val clientId: String,
    val clientSecret: String,
) {
    override fun toString() = "AccountsProperties($url, $realm, $clientId)"
}

/**
 * Each key is a client of Keycloak that signs in for itself. Mappers write into its tokens which tenant it acts for
 * and what it may do; nothing else of the client can be changed by who has the key.
 */
@Component
@EnableConfigurationProperties(AccountsProperties::class)
class KeycloakKeys(
    private val properties: AccountsProperties,
) : KeyAccounts {
    private val http =
        RestClient
            .builder()
            .baseUrl(properties.url)
            .requestFactory(
                JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build())
                    .apply { setReadTimeout(READ_TIMEOUT) },
            ).build()

    @Volatile
    private var login: Login? = null

    @Suppress("SwallowedException") // it exists, which is what was wanted
    override fun open(
        tenant: TenantId,
        key: ApiKey,
    ): String =
        calling {
            try {
                http
                    .post()
                    .uri("/admin/realms/{realm}/clients", properties.realm)
                    .headers(::signIn)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(client(tenant, key))
                    .retrieve()
                    .toBodilessEntity()
            } catch (known: HttpClientErrorException.Conflict) {
                // The answer to the first request was lost.
            }
            val id = checkNotNull(find(key.id)) { "Keycloak forgot a client" }
            val answer =
                http
                    .get()
                    .uri("$CLIENT/client-secret", properties.realm, id)
                    .headers(::signIn)
                    .retrieve()
                    .body<Map<String, Any?>>()
            "${checkNotNull(answer?.get("value")) { "The client has no secret" }}"
        }

    override fun close(key: ApiKeyId) =
        calling {
            find(key)?.let {
                http
                    .delete()
                    .uri(CLIENT, properties.realm, it)
                    .headers(::signIn)
                    .retrieve()
                    .toBodilessEntity()
            }
            Unit
        }

    override fun allow(
        key: ApiKeyId,
        isAllowed: Boolean,
    ) = calling {
        find(key)?.let {
            http
                .put()
                .uri(CLIENT, properties.realm, it)
                .headers(::signIn)
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapOf("clientId" to key.clientId(), "enabled" to isAllowed)) // the rest stays as it is
                .retrieve()
                .toBodilessEntity()
        }
        Unit
    }

    /** The id Keycloak gave to the client, or null when there is none. */
    private fun find(key: ApiKeyId): String? =
        http
            .get()
            .uri("/admin/realms/{realm}/clients?clientId={client}", properties.realm, key.clientId())
            .headers(::signIn)
            .retrieve()
            .body<List<Map<String, Any?>>>()
            ?.firstOrNull()
            ?.let { "${it["id"]}" }

    private fun client(
        tenant: TenantId,
        key: ApiKey,
    ) = mapOf(
        "clientId" to key.id.clientId(),
        "name" to "Key of a tenant",
        "enabled" to true,
        "publicClient" to false,
        "serviceAccountsEnabled" to true,
        "standardFlowEnabled" to false,
        "implicitFlowEnabled" to false,
        "directAccessGrantsEnabled" to false,
        "fullScopeAllowed" to false,
        "protocol" to "openid-connect",
        "protocolMappers" to
            listOf(
                mapper(
                    "audience",
                    "oidc-audience-mapper",
                    "included.custom.audience" to "vivara-api",
                ),
                claim("tid", "$tenant", "String"),
                // It tells the services and the gateway that no person sits behind the token.
                claim("key_of", "$tenant", "String"),
                // So that the audit trail says which key it was.
                claim("key_id", "${key.id}", "String"),
                claim("perms", key.grants.joinToString(",", "[", "]") { "\"${it.permission}\"" }, "JSON"),
            ),
    )

    private fun claim(
        name: String,
        value: String,
        type: String,
    ) = mapper(
        name,
        "oidc-hardcoded-claim-mapper",
        "claim.name" to name,
        "claim.value" to value,
        "jsonType.label" to type,
    )

    private fun mapper(
        name: String,
        kind: String,
        vararg config: Pair<String, String>,
    ) = mapOf(
        "name" to name,
        "protocol" to "openid-connect",
        "protocolMapper" to kind,
        "config" to config.toMap() + mapOf("access.token.claim" to "true", "id.token.claim" to "false"),
    )

    private fun <T> calling(work: () -> T): T =
        try {
            work()
        } catch (failure: RestClientException) {
            login = null // it may have been revoked
            throw PlatformException(
                PlatformErrors.UNAVAILABLE,
                "Keys cannot be changed now. Try again later.",
                cause = failure,
            )
        }

    private fun signIn(headers: HttpHeaders) {
        val now = time.now()
        val current = login?.takeIf { now < it.until } ?: logIn(now).also { login = it }
        headers.setBearerAuth(current.token)
    }

    private fun logIn(now: Instant): Login {
        val form = LinkedMultiValueMap<String, String>()
        form.add("grant_type", "client_credentials")
        form.add("client_id", properties.clientId)
        form.add("client_secret", properties.clientSecret)
        val answer =
            http
                .post()
                .uri("/realms/{realm}/protocol/openid-connect/token", properties.realm)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body<Map<String, Any?>>()
                .orEmpty()
        val seconds = (answer["expires_in"] as Number).toLong()
        return Login("${answer["access_token"]}", now.plusSeconds(seconds).minus(MARGIN))
    }

    private class Login(
        val token: String,
        val until: Instant,
    )

    private companion object {
        const val CLIENT = "/admin/realms/{realm}/clients/{id}"
        val time = TimeSource.system()
        val MARGIN: Duration = Duration.ofSeconds(10)
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(1)
        val READ_TIMEOUT: Duration = Duration.ofSeconds(5)
    }
}
