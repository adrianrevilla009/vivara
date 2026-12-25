package io.github.adrianrevilla009.vivara.integration.application

import io.github.adrianrevilla009.vivara.integration.domain.Address
import io.github.adrianrevilla009.vivara.integration.domain.Delivery
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryId
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryState
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.integration.domain.Webhook
import io.github.adrianrevilla009.vivara.integration.domain.WebhookId
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.temporal.ChronoUnit
import java.util.UUID

/** A webhook and, this once, the secret its messages are signed with. */
class NewWebhook(
    val id: WebhookId,
    val secret: SigningSecret,
)

/** The stores of webhooks and of what is on its way to them. */
class Post(
    val webhooks: Webhooks,
    val deliveries: Deliveries,
)

class ManageWebhooks(
    private val work: Work,
    private val log: CommandLog,
    private val post: Post,
    private val caller: Caller,
    private val trail: Trail,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun all(context: RequestContext): Outcome<Refusal, List<Webhook>> =
        context.ifAllowed { Outcome.success(work.run(context.tenantId) { post.webhooks.all() }) }

    fun add(
        context: RequestContext,
        key: IdempotencyKey,
        address: Address,
        topics: Set<Topic>,
    ): Outcome<Refusal, NewWebhook> =
        context.ifAllowed {
            val new = Webhook(WebhookId(ids.next()), address, topics, now())
            if (caller.accepts(new)) {
                work.runAlone(context.tenantId) { add(context, key, new) }
            } else {
                refused(Refusal.NOT_SECURE)
            }
        }

    private fun add(
        context: RequestContext,
        key: IdempotencyKey,
        new: Webhook,
    ): Outcome<Refusal, NewWebhook> {
        val same = Fingerprint.of(context.actor, "webhook", "${new.address}", new.topics.sorted().joinToString())
        val result =
            log.once(context.tenantId, key, same) {
                if (post.webhooks.all().size >= Webhook.MOST) return@once refused(Refusal.TOO_MANY)
                post.webhooks.add(new, SigningSecret.generate())
                // Without its path: some services put a password there.
                val details = mapOf("host" to new.address.value.host, "topics" to new.topics.joinToString { it.key })
                trail.record(context.tenantId, context.actor, "webhook.added", "webhook" to "${new.id}", details)
                Outcome.success("${new.id}")
            }
        return when (result) {
            is Outcome.Failure -> {
                result
            }

            is Outcome.Success -> {
                val id = WebhookId(UUID.fromString(result.value))
                post.webhooks.secretOf(id)?.let { Outcome.success(NewWebhook(id, it)) } ?: refused(Refusal.NOT_FOUND)
            }
        }
    }

    fun remove(
        context: RequestContext,
        id: WebhookId,
    ): Outcome<Refusal, Unit> =
        inTenant(context) {
            if (post.webhooks.remove(id)) {
                trail.record(context.tenantId, context.actor, "webhook.removed", "webhook" to "$id", emptyMap())
                Outcome.success(Unit)
            } else {
                refused(Refusal.NOT_FOUND)
            }
        }

    /** After it failed for days. */
    fun switchOn(
        context: RequestContext,
        id: WebhookId,
    ): Outcome<Refusal, Unit> =
        inTenant(context) {
            val found = post.webhooks.findToChange(id)
            if (found == null) {
                refused(Refusal.NOT_FOUND)
            } else {
                post.webhooks.save(found.switchedOn())
                Outcome.success(post.deliveries.hurry(id, now()))
            }
        }

    fun deliveries(
        context: RequestContext,
        id: WebhookId,
    ): Outcome<Refusal, List<Delivery>> =
        inTenant(context) {
            if (post.webhooks.all().any { it.id == id }) {
                Outcome.success(post.deliveries.of(id, SHOWN))
            } else {
                refused(Refusal.NOT_FOUND)
            }
        }

    /** Whether it arrived or not: the receiver may have lost it. One that waits already goes at once. */
    fun sendAgain(
        context: RequestContext,
        id: DeliveryId,
    ): Outcome<Refusal, Unit> =
        inTenant(context) {
            val found = post.deliveries.find(id)
            when {
                found == null -> {
                    refused(Refusal.NOT_FOUND)
                }

                post.webhooks.findToChange(found.webhook)?.isOff == true -> {
                    refused(Refusal.IS_OFF)
                }

                found.state == DeliveryState.PENDING -> {
                    Outcome.success(
                        post.deliveries.save(found.copy(nextAt = now())),
                    )
                }

                else -> {
                    Outcome.success(post.deliveries.save(found.again(now())))
                }
            }
        }

    private fun <T : Any> inTenant(
        context: RequestContext,
        then: () -> Outcome<Refusal, T>,
    ): Outcome<Refusal, T> = context.ifAllowed { work.run(context.tenantId, then) }

    private fun now() = time.now().truncatedTo(ChronoUnit.MILLIS)

    private companion object {
        const val SHOWN = 50
    }
}
