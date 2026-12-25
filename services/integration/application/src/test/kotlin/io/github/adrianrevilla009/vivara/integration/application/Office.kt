package io.github.adrianrevilla009.vivara.integration.application

import io.github.adrianrevilla009.vivara.integration.domain.ApiKey
import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.integration.domain.Delivery
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryId
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryState
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.integration.domain.Webhook
import io.github.adrianrevilla009.vivara.integration.domain.WebhookId
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** The service in memory, for one tenant. */
class Office {
    val tenant = TenantId.new()
    val administrator = RequestContext(tenant, Actor.User(ActorId.new()), setOf(INTEGRATIONS_MANAGE))
    val trainer = administrator.copy(permissions = emptySet())
    var now: Instant = Instant.parse("2026-01-12T10:00:00Z")
    private var isInside = false

    val keys = mutableListOf<ApiKey>()
    val accounts = mutableMapOf<ApiKeyId, Boolean>()
    val hooks = linkedMapOf<WebhookId, Webhook>()
    private val secrets = mutableMapOf<WebhookId, SigningSecret>()
    val deliveries = linkedMapOf<DeliveryId, Delivery>()
    val trail = mutableListOf<String>()
    val counted = mutableListOf<String>()
    val calls = mutableListOf<Triple<Webhook, Map<String, String>, String>>()

    /** What the address outside does. */
    var answer: (Webhook) -> Answer = { Answer(true, "HTTP 204") }
    var isKeycloakUp = true
    private var isAtRest = false

    /** What others do while Keycloak makes an account. */
    var whileOpening: () -> Unit = {}

    fun pass(duration: Duration) {
        now += duration
    }

    private val time = TimeSource { now }

    private val work =
        object : Work {
            override fun <T : Any> run(
                tenant: TenantId,
                work: () -> T,
            ): T {
                check(tenant == this@Office.tenant && !isInside) { "Another tenant or a transaction in another" }
                isInside = true
                return try {
                    work()
                } finally {
                    isInside = false
                }
            }

            override fun <T : Any> runAlone(
                tenant: TenantId,
                work: () -> T,
            ): T = run(tenant, work)
        }

    private val answers = mutableMapOf<IdempotencyKey, Pair<Fingerprint, String>>()
    private val log =
        CommandLog { _, key, fingerprint, command ->
            val known = answers[key]
            when {
                known == null -> {
                    command().also { if (it is Outcome.Success) answers[key] = fingerprint to it.value }
                }

                known.first == fingerprint -> {
                    Outcome.success(known.second)
                }

                else -> {
                    Outcome.failure(Refusal.KEY_REUSED)
                }
            }
        }

    private val keyStore =
        object : ApiKeys {
            override fun all() = keys.toList()

            override fun add(key: ApiKey) {
                keys += key
            }

            override fun remove(id: ApiKeyId) = keys.removeIf { it.id == id }

            override fun areAtRest() = isAtRest

            override fun rest(isAtRest: Boolean) {
                this@Office.isAtRest = isAtRest
            }
        }

    private val keycloak =
        object : KeyAccounts {
            override fun open(
                tenant: TenantId,
                key: ApiKey,
            ): String {
                check(isKeycloakUp && !isInside) { "Keycloak is away, or holds a transaction open" }
                whileOpening()
                accounts.putIfAbsent(key.id, true)
                return "secret of ${key.id}"
            }

            override fun close(key: ApiKeyId) {
                check(isKeycloakUp && !isInside) { "Keycloak is away, or holds a transaction open" }
                accounts -= key
            }

            override fun allow(
                key: ApiKeyId,
                isAllowed: Boolean,
            ) {
                accounts.computeIfPresent(key) { _, _ -> isAllowed }
            }
        }

    private val webhooks =
        object : Webhooks {
            override fun all() = hooks.values.toList()

            override fun listening(topic: Topic) = all().filter { topic in it.topics && !it.isOff }

            override fun findToChange(id: WebhookId) = hooks[id]

            override fun secretOf(id: WebhookId) = secrets[id]

            override fun add(
                webhook: Webhook,
                secret: SigningSecret,
            ) {
                hooks[webhook.id] = webhook
                secrets[webhook.id] = secret
            }

            override fun save(webhook: Webhook) {
                hooks[webhook.id] = webhook
            }

            override fun remove(id: WebhookId): Boolean {
                deliveries.values.removeIf { it.webhook == id }
                secrets -= id
                return hooks.remove(id) != null
            }
        }

    private val deliveryStore =
        object : Deliveries {
            override fun add(delivery: Delivery) = save(delivery)

            override fun of(
                webhook: WebhookId,
                limit: Int,
            ) = deliveries.values
                .filter { it.webhook == webhook }
                .reversed()
                .take(limit)

            override fun find(id: DeliveryId) = deliveries[id]

            override fun claim(
                id: DeliveryId,
                now: Instant,
                until: Instant,
            ) = deliveries[id]
                ?.takeIf { it.state == DeliveryState.PENDING && it.nextAt <= now }
                ?.let { it.copy(attempts = it.attempts + 1, nextAt = until) }
                ?.also(::save)

            override fun hurry(
                webhook: WebhookId,
                now: Instant,
            ) = deliveries.values
                .filter { it.webhook == webhook && it.state == DeliveryState.PENDING }
                .forEach { save(it.copy(nextAt = now)) }

            override fun save(delivery: Delivery) {
                deliveries[delivery.id] = delivery
            }

            override fun removeOlder(than: Instant) {
                deliveries.values.removeIf { it.createdAt < than }
            }
        }

    private val queue =
        object : Queue {
            override fun due(
                now: Instant,
                each: Int,
                limit: Int,
            ) = deliveries.values
                .filter { it.state == DeliveryState.PENDING && it.nextAt <= now && hooks[it.webhook]?.isOff == false }
                .groupBy { it.webhook }
                .values
                .flatMap { it.take(each) }
                .take(limit)
                .map { Due(tenant, it.webhook, it.id) }

            override fun tenantsWithOlder(than: Instant) =
                listOf(tenant).filter { deliveries.values.any { it.createdAt < than } }
        }

    private val caller =
        object : Caller {
            override fun accepts(webhook: Webhook) = webhook.address.value.scheme == "https"

            override fun call(
                webhook: Webhook,
                headers: Map<String, String>,
                body: String,
            ): Answer {
                check(!isInside) { "No call may hold a transaction open" }
                calls += Triple(webhook, headers, body)
                return answer(webhook)
            }
        }

    private val record =
        Trail { _, _, action, target, details -> trail += "$action ${target.second} $details" }
    private val post = Post(webhooks, deliveryStore)

    val manageKeys = ManageKeys(work, log, keyStore, keycloak, record, time)
    val manageWebhooks = ManageWebhooks(work, log, post, caller, record, time)

    private val handled = mutableSetOf<UUID>()
    val tellNews =
        TellNews(work, { _, event -> handled.add(event) }, queue, post, caller, Outcomes(counted::add, time))
}
