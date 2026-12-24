package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.tenant.application.Accounts
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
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
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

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
 * Writes the active tenant into user attributes; mappers of the realm copy
 * them into tokens. People cannot edit these attributes themselves.
 */
@Component
@EnableConfigurationProperties(AccountsProperties::class)
class KeycloakAccounts(
    private val properties: AccountsProperties,
) : Accounts {
    private val http =
        RestClient
            .builder()
            .baseUrl(properties.url)
            .requestFactory(
                JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build())
                    .apply { setReadTimeout(READ_TIMEOUT) },
            ).build()

    // Each caller holds a database connection; a slow Keycloak must leave some for others.
    private val lines = Semaphore(MAX_AT_ONCE, true)

    private val login = ServiceLogin(http, properties)

    override fun activeTenant(person: ActorId): TenantId? =
        calling {
            val stored = user(person)?.attributes()?.get(TENANT)?.firstOrNull()
            stored?.let(TenantId::parse)
        }

    override fun activate(
        person: ActorId,
        tenant: Tenant,
        role: Role,
    ) = replace(
        person,
        mapOf(
            TENANT to listOf("${tenant.id}"),
            "role" to listOf(role.name),
            "perms" to role.permissions.map { it.value },
            "tz" to listOf(tenant.timeZone.id),
            "tenant_locale" to listOf(tenant.language.tag),
        ),
    )

    override fun deactivate(person: ActorId) = replace(person, emptyMap())

    @Suppress("SwallowedException") // gone is what it should be
    override fun remove(person: ActorId) =
        calling {
            try {
                http
                    .delete()
                    .uri(USER, properties.realm, "$person")
                    .headers { it.setBearerAuth(login.token()) }
                    .retrieve()
                    .toBodilessEntity()
            } catch (missing: HttpClientErrorException.NotFound) {
                // An erasure is asked for twice.
            }
            Unit
        }

    override fun activeIn(tenant: TenantId): List<ActorId> =
        calling {
            http
                .get()
                .uri("/admin/realms/{realm}/users?q={query}&max={max}", properties.realm, "$TENANT:$tenant", PAGE)
                .headers { it.setBearerAuth(login.token()) }
                .retrieve()
                .body<List<Map<String, Any?>>>()
                .orEmpty()
                .map { ActorId.parse("${it["id"]}") }
        }

    /** Keycloak replaces what it gets, so everything else about the user is sent back as it was. */
    private fun replace(
        person: ActorId,
        claims: Map<String, List<String>>,
    ) = calling {
        user(person)?.let { user ->
            http
                .put()
                .uri(USER, properties.realm, "$person")
                .headers { it.setBearerAuth(login.token()) }
                .contentType(MediaType.APPLICATION_JSON)
                .body(user - NOT_OURS + ("attributes" to user.attributes() - OURS + claims))
                .retrieve()
                .toBodilessEntity()
        }
        Unit
    }

    /** Null when the account was deleted. */
    @Suppress("SwallowedException") // a missing account is an answer
    private fun user(person: ActorId): Map<String, Any?>? =
        try {
            http
                .get()
                .uri(USER, properties.realm, "$person")
                .headers { it.setBearerAuth(login.token()) }
                .retrieve()
                .body<Map<String, Any?>>()
        } catch (missing: HttpClientErrorException.NotFound) {
            null
        }

    private fun Map<String, Any?>.attributes(): Map<String, List<String>> =
        (this["attributes"] as? Map<*, *>).orEmpty().entries.associate { (name, values) ->
            "$name" to (values as? List<*>).orEmpty().map { "$it" }
        }

    private fun <T> calling(work: () -> T): T {
        if (!lines.tryAcquire(PATIENCE_MS, TimeUnit.MILLISECONDS)) throw unavailable(null)
        try {
            return work()
        } catch (failure: RestClientException) {
            login.forget() // it may have been revoked
            throw unavailable(failure)
        } finally {
            lines.release()
        }
    }

    private fun unavailable(cause: Throwable?) =
        PlatformException(PlatformErrors.UNAVAILABLE, "Accounts cannot be changed now. Try again later.", cause = cause)

    private companion object {
        const val USER = "/admin/realms/{realm}/users/{id}"
        const val TENANT = "tid"
        val OURS = setOf(TENANT, "role", "perms", "tz", "tenant_locale")
        const val PAGE = 100
        const val MAX_AT_ONCE = 2
        const val PATIENCE_MS = 500L

        /** Left out, so that an administrator's change in the same moment is not undone. */
        val NOT_OURS = setOf("enabled", "emailVerified", "requiredActions")
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(1)
        val READ_TIMEOUT: Duration = Duration.ofSeconds(3)
    }
}

/** The service's own access token, renewed shortly before it expires. */
private class ServiceLogin(
    private val http: RestClient,
    private val properties: AccountsProperties,
) {
    private val time = TimeSource.system()

    @Volatile
    private var current: Token? = null

    fun token(): String = (current?.takeIf { time.now() < it.until } ?: logIn().also { current = it }).value

    fun forget() {
        current = null
    }

    private fun logIn(): Token {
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
        return Token("${answer["access_token"]}", time.now().plusSeconds(seconds).minus(MARGIN))
    }

    private class Token(
        val value: String,
        val until: Instant,
    )

    private companion object {
        val MARGIN: Duration = Duration.ofSeconds(10)
    }
}
