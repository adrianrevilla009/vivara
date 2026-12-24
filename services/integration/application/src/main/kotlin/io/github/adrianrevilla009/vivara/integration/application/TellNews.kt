package io.github.adrianrevilla009.vivara.integration.application

import io.github.adrianrevilla009.vivara.integration.domain.Delivery
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryId
import io.github.adrianrevilla009.vivara.integration.domain.News
import io.github.adrianrevilla009.vivara.integration.domain.Webhook
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService

/**
 * Tells the tools of a tenant what happened. An event becomes one delivery for each webhook that listens. Nothing
 * is sent inside a transaction: a delivery is claimed, sent, and then noted. A crash in between sends it again, so a
 * message arrives at least once, always with the id of its event.
 */
class TellNews(
    private val work: Work,
    private val handled: HandledEvents,
    private val queue: Queue,
    private val post: Post,
    private val caller: Caller,
    private val outcomes: Outcomes,
) {
    private val time = outcomes.time
    private val ids = UuidV7(time)

    fun hear(
        tenant: TenantId,
        news: News,
    ) = work.run(tenant) {
        if (handled.firstTime(tenant, news.event)) {
            post.webhooks.listening(news.topic).forEach {
                post.deliveries.add(Delivery(DeliveryId(ids.next()), it.id, news, now(), now()))
            }
        }
    }

    /**
     * Sends what is due, to all webhooks at once, so that a slow one holds others back for no longer than [ROUND]
     * and one call.
     * Returns whether there may be more.
     */
    fun sendDue(threads: ExecutorService): Boolean {
        val due = queue.due(time.now(), EACH, BATCH)
        val calls = due.groupBy { it.webhook }.values.map { Callable { sendAll(it) } }
        return threads.invokeAll(calls).map { it.get() }.any { it } && due.size == BATCH
    }

    /** One after another; after the first that fails, or when the time is up, the others wait for the next round. */
    private fun sendAll(due: List<Due>): Boolean {
        val end = time.now() + ROUND
        return due.all { time.now() < end && send(it) }
    }

    private fun send(due: Due): Boolean {
        val leaving = work.run(due.tenant) { listOfNotNull(claim(due)) }.firstOrNull() ?: return true
        val answer = caller.call(leaving.webhook, leaving.headers, leaving.delivery.news.body)
        work.run(due.tenant) { note(leaving.delivery, answer) }
        outcomes.tally.count(if (answer.arrived) "arrived" else "failed")
        return answer.arrived
    }

    private class Leaving(
        val webhook: Webhook,
        val delivery: Delivery,
        val headers: Map<String, String>,
    )

    private fun claim(due: Due): Leaving? {
        val now = time.now()
        val webhook = post.webhooks.findToChange(due.webhook)?.takeIf { !it.isOff }
        val secret = webhook?.let { post.webhooks.secretOf(it.id) }
        val delivery = secret?.let { post.deliveries.claim(due.delivery, now, now + CLAIM) }
        return delivery?.let { Leaving(webhook, it, headers(it.news, secret, now)) }
    }

    private fun headers(
        news: News,
        secret: SigningSecret,
        now: Instant,
    ) = mapOf(
        "webhook-id" to "${news.event}",
        "webhook-timestamp" to "${now.epochSecond}",
        "webhook-signature" to secret.sign("${news.event}", now, news.body),
    )

    private fun note(
        delivery: Delivery,
        answer: Answer,
    ) {
        // Read again: it may have been removed or changed while the call lasted.
        val webhook = post.webhooks.findToChange(delivery.webhook) ?: return
        if (answer.arrived) {
            post.deliveries.save(delivery.arrived(answer.outcome))
            if (webhook.failingSince != null) post.webhooks.save(webhook.arrived())
        } else {
            post.deliveries.save(delivery.failed(answer.outcome, now()))
            post.webhooks.save(webhook.failed(now()))
        }
    }

    /** Deliveries name people and are of use for some days only. */
    fun forgetOld() {
        val end = time.now() - KEEP
        queue.tenantsWithOlder(end).forEach { work.run(it) { post.deliveries.removeOlder(end) } }
    }

    private fun now() = time.now().truncatedTo(ChronoUnit.MILLIS)

    companion object {
        /** For one webhook in one round. */
        const val EACH = 5
        const val BATCH = 100
        val ROUND: Duration = Duration.ofSeconds(5)

        /** Longer than any call takes. */
        val CLAIM: Duration = Duration.ofMinutes(2)
        val KEEP: Duration = Duration.ofDays(7)
    }
}

/** Where the results of deliveries go, and the clock that they follow. */
class Outcomes(
    val tally: Tally,
    val time: TimeSource,
)
