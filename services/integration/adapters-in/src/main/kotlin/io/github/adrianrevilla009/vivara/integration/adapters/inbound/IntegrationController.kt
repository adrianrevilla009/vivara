package io.github.adrianrevilla009.vivara.integration.adapters.inbound

import io.github.adrianrevilla009.vivara.integration.application.ManageKeys
import io.github.adrianrevilla009.vivara.integration.application.ManageWebhooks
import io.github.adrianrevilla009.vivara.integration.application.clientId
import io.github.adrianrevilla009.vivara.integration.domain.Address
import io.github.adrianrevilla009.vivara.integration.domain.ApiKey
import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.integration.domain.Delivery
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryId
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryState
import io.github.adrianrevilla009.vivara.integration.domain.Grant
import io.github.adrianrevilla009.vivara.integration.domain.KeyName
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.integration.domain.Webhook
import io.github.adrianrevilla009.vivara.integration.domain.WebhookId
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

data class NewKeyRequest(
    val name: String?,
    val permissions: List<String>?,
)

data class NewWebhookRequest(
    val url: String?,
    val events: List<String>?,
)

data class Items<T>(
    val items: List<T>,
)

data class KeyMessage(
    val id: UUID,
    val name: String,
    val permissions: List<String>,
    val createdAt: Instant,
)

data class CreatedKey(
    val id: UUID,
    val clientId: String,
    val clientSecret: String,
)

data class WebhookMessage(
    val id: UUID,
    val url: String,
    val events: List<String>,
    val createdAt: Instant,
    val failingSince: Instant?,
    val on: Boolean,
)

data class CreatedWebhook(
    val id: UUID,
    val secret: String,
)

data class DeliveryMessage(
    val id: UUID,
    val eventId: UUID,
    val event: String,
    val state: String,
    val attempts: Int,
    val outcome: String?,
    val createdAt: Instant,
    val nextAt: Instant?,
)

private fun ApiKey.toKeyMessage() =
    KeyMessage(
        id.value,
        "$name",
        grants.sorted().map {
            it.permission.value
        },
        createdAt,
    )

private fun Webhook.toWebhookMessage() =
    WebhookMessage(id.value, "$address", topics.sorted().map { it.key }, createdAt, failingSince, on = !isOff)

private fun Delivery.toDeliveryMessage() =
    DeliveryMessage(
        id.value,
        news.event,
        news.topic.key,
        state.name,
        attempts,
        outcome,
        createdAt,
        nextAt.takeIf { state == DeliveryState.PENDING },
    )

/** Implements `contracts/openapi/integration/v1.yaml`. */
@RestController
class IntegrationController(
    private val keys: ManageKeys,
    private val webhooks: ManageWebhooks,
) {
    @GetMapping("/v1/api-keys")
    fun keys(context: RequestContext) = Items(keys.all(context).orRefuse().map { it.toKeyMessage() })

    @PostMapping("/v1/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    fun createKey(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: NewKeyRequest,
    ): CreatedKey {
        val name = field("/name", "must have 1 to ${KeyName.MAX_LENGTH} characters") { request.name?.let(::KeyName) }
        val grants =
            field("/permissions", "must name some of ${Grant.entries.map { it.permission }}") {
                request.permissions
                    ?.map { one -> Grant.entries.first { it.permission.value == one } }
                    ?.toSet()
                    ?.ifEmpty { null }
            }
        val new = keys.create(context, parsed("Idempotency-Key") { IdempotencyKey(key) }, name, grants).orRefuse()
        return CreatedKey(new.id.value, new.id.clientId(), new.secret)
    }

    @DeleteMapping("/v1/api-keys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun endKey(
        context: RequestContext,
        @PathVariable id: String,
    ) = keys.end(context, ApiKeyId(uuid(id))).orRefuse()

    @GetMapping("/v1/webhooks")
    fun webhooks(context: RequestContext) = Items(webhooks.all(context).orRefuse().map { it.toWebhookMessage() })

    @PostMapping("/v1/webhooks")
    @ResponseStatus(HttpStatus.CREATED)
    fun addWebhook(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: NewWebhookRequest,
    ): CreatedWebhook {
        val address = field("/url", "must be a web address") { request.url?.let(Address::parse) }
        val topics =
            field("/events", "must name some of ${Topic.entries.map { it.key }}") {
                request.events
                    ?.map { one -> Topic.entries.first { it.key == one } }
                    ?.toSet()
                    ?.ifEmpty { null }
            }
        val new = webhooks.add(context, parsed("Idempotency-Key") { IdempotencyKey(key) }, address, topics).orRefuse()
        return CreatedWebhook(new.id.value, new.secret.value)
    }

    @DeleteMapping("/v1/webhooks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removeWebhook(
        context: RequestContext,
        @PathVariable id: String,
    ) = webhooks.remove(context, WebhookId(uuid(id))).orRefuse()

    @PostMapping("/v1/webhooks/{id}/activation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun switchOn(
        context: RequestContext,
        @PathVariable id: String,
    ) = webhooks.switchOn(context, WebhookId(uuid(id))).orRefuse()

    @GetMapping("/v1/webhooks/{id}/deliveries")
    fun deliveries(
        context: RequestContext,
        @PathVariable id: String,
    ) = Items(webhooks.deliveries(context, WebhookId(uuid(id))).orRefuse().map { it.toDeliveryMessage() })

    @PostMapping("/v1/deliveries/{id}/redelivery")
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun sendAgain(
        context: RequestContext,
        @PathVariable id: String,
    ) = webhooks.sendAgain(context, DeliveryId(uuid(id))).orRefuse()

    private fun uuid(text: String) = parsed("id") { UUID.fromString(text) }
}
