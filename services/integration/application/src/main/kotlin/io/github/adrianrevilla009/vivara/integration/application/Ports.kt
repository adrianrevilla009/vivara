package io.github.adrianrevilla009.vivara.integration.application

import io.github.adrianrevilla009.vivara.integration.domain.ApiKey
import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.integration.domain.Delivery
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryId
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.integration.domain.Webhook
import io.github.adrianrevilla009.vivara.integration.domain.WebhookId
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.time.Instant
import java.util.UUID

/** Make and end the keys and webhooks of a tenant. */
val INTEGRATIONS_MANAGE = Permission("integrations:manage")

/** Why a request was refused; expected outcomes, not errors. */
enum class Refusal {
    NOT_ALLOWED,
    NOT_FOUND,
    KEY_REUSED,
    TOO_MANY,

    /** Nothing is sent to a webhook that is switched off. */
    IS_OFF,

    /** Only secure addresses are called. */
    NOT_SECURE,
}

internal fun refused(reason: Refusal): Outcome<Refusal, Nothing> = Outcome.failure(reason)

internal fun <T> RequestContext.ifAllowed(then: () -> Outcome<Refusal, T>): Outcome<Refusal, T> =
    if (INTEGRATIONS_MANAGE in permissions) then() else refused(Refusal.NOT_ALLOWED)

/** Runs work in one transaction that sees one tenant's data. */
interface Work {
    fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T

    /** The same, one after another within a tenant, for what is counted before something is added. */
    fun <T : Any> runAlone(
        tenant: TenantId,
        work: () -> T,
    ): T
}

/** Runs a command once per key and forgets refusals; call it inside [Work]. */
fun interface CommandLog {
    fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String>
}

/** The events that were told already. */
fun interface HandledEvents {
    fun firstTime(
        tenant: TenantId,
        event: UUID,
    ): Boolean
}

interface ApiKeys {
    /** Oldest first. */
    fun all(): List<ApiKey>

    fun add(key: ApiKey)

    fun remove(id: ApiKeyId): Boolean

    /** Whether the tenant is suspended, as far as we heard. */
    fun areAtRest(): Boolean

    fun rest(isAtRest: Boolean)
}

/** Keycloak, where a program signs in with its key. Every call may be repeated. */
interface KeyAccounts {
    /** Makes the account if it does not exist, and returns its secret. */
    fun open(
        tenant: TenantId,
        key: ApiKey,
    ): String

    fun close(key: ApiKeyId)

    /** While a tenant is suspended its keys open nothing. */
    fun allow(
        key: ApiKeyId,
        isAllowed: Boolean,
    )
}

/** The name a program signs in with. */
fun ApiKeyId.clientId() = "vivara-key-$this"

interface Webhooks {
    /** Oldest first. */
    fun all(): List<Webhook>

    fun listening(topic: Topic): List<Webhook>

    /** Nobody else changes it until the transaction ends. */
    fun findToChange(id: WebhookId): Webhook?

    fun secretOf(id: WebhookId): SigningSecret?

    fun add(
        webhook: Webhook,
        secret: SigningSecret,
    )

    fun save(webhook: Webhook)

    /** With everything on its way to it. */
    fun remove(id: WebhookId): Boolean
}

interface Deliveries {
    fun add(delivery: Delivery)

    /** The newest first. */
    fun of(
        webhook: WebhookId,
        limit: Int,
    ): List<Delivery>

    fun find(id: DeliveryId): Delivery?

    /** Takes one that is due and counts the attempt; until [until] nobody else gets it. */
    fun claim(
        id: DeliveryId,
        now: Instant,
        until: Instant,
    ): Delivery?

    fun save(delivery: Delivery)

    /** What waits for this webhook is due at [now]. */
    fun hurry(
        webhook: WebhookId,
        now: Instant,
    )

    fun removeOlder(than: Instant)
}

/** Finds deliveries of all tenants; every change happens in the [Work] of one. */
interface Queue {
    /** Those due at [now], the oldest first, and only a few for each webhook. */
    fun due(
        now: Instant,
        each: Int,
        limit: Int,
    ): List<Due>

    fun tenantsWithOlder(than: Instant): List<TenantId>
}

data class Due(
    val tenant: TenantId,
    val webhook: WebhookId,
    val delivery: DeliveryId,
)

/** Calls an address outside. [Answer.arrived] means that it took the message. */
interface Caller {
    /** Whether the address is one that is ever called, as far as its text says. */
    fun accepts(webhook: Webhook): Boolean

    fun call(
        webhook: Webhook,
        headers: Map<String, String>,
        body: String,
    ): Answer
}

/** [outcome] is for the administrator of the tenant: a status, or in a few words what went wrong. */
data class Answer(
    val arrived: Boolean,
    val outcome: String,
)

/** Counts what became of deliveries, for dashboards and alerts. */
fun interface Tally {
    fun count(outcome: String)
}

fun interface Trail {
    fun record(
        tenant: TenantId,
        actor: Actor,
        action: String,
        target: Pair<String, String>,
        details: Map<String, String>,
    )
}
