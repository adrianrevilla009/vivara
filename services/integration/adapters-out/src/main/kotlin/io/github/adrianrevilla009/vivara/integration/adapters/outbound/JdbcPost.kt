package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import io.github.adrianrevilla009.vivara.integration.application.Deliveries
import io.github.adrianrevilla009.vivara.integration.application.Due
import io.github.adrianrevilla009.vivara.integration.application.Queue
import io.github.adrianrevilla009.vivara.integration.application.SigningSecret
import io.github.adrianrevilla009.vivara.integration.application.Webhooks
import io.github.adrianrevilla009.vivara.integration.domain.Address
import io.github.adrianrevilla009.vivara.integration.domain.Delivery
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryId
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryState
import io.github.adrianrevilla009.vivara.integration.domain.News
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.integration.domain.Webhook
import io.github.adrianrevilla009.vivara.integration.domain.WebhookId
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant

@Repository
class JdbcWebhooks(
    private val jdbc: JdbcClient,
) : Webhooks {
    override fun all() =
        jdbc
            .sql("SELECT * FROM webhook ORDER BY id")
            .query(::read)
            .list()
            .filterNotNull()

    override fun listening(topic: Topic): List<Webhook> =
        jdbc
            .sql("SELECT * FROM webhook WHERE :topic = ANY (topics) AND NOT is_off ORDER BY id")
            .param("topic", topic.name)
            .query(::read)
            .list()
            .filterNotNull()

    override fun findToChange(id: WebhookId): Webhook? =
        jdbc
            .sql("SELECT * FROM webhook WHERE id = :id FOR UPDATE")
            .param("id", id.value)
            .query(::read)
            .optional()
            .orElse(null)

    override fun secretOf(id: WebhookId): SigningSecret? =
        jdbc
            .sql("SELECT secret FROM webhook WHERE id = :id")
            .param("id", id.value)
            .query { row, _ -> SigningSecret(row.getString("secret")) }
            .optional()
            .orElse(null)

    override fun add(
        webhook: Webhook,
        secret: SigningSecret,
    ) {
        jdbc
            .sql(
                "INSERT INTO webhook (tenant_id, id, address, topics, secret, created_at) " +
                    "VALUES ($TENANT, :id, :address, :topics, :secret, :created)",
            ).param("id", webhook.id.value)
            .param("address", "${webhook.address}")
            .param("topics", webhook.topics.map { it.name }.toTypedArray())
            .param("secret", secret.value)
            .param("created", webhook.createdAt.sql())
            .update()
    }

    override fun save(webhook: Webhook) {
        jdbc
            .sql("UPDATE webhook SET failing_since = :since, is_off = :off WHERE id = :id")
            .param("id", webhook.id.value)
            .param("since", webhook.failingSince?.sql())
            .param("off", webhook.isOff)
            .update()
    }

    override fun remove(id: WebhookId): Boolean =
        jdbc.sql("DELETE FROM webhook WHERE id = :id").param("id", id.value).update() == 1

    @Suppress("UNUSED_PARAMETER") // the number of the row, which a mapper gets
    private fun read(
        row: ResultSet,
        number: Int,
    ) = Webhook(
        WebhookId(row.uuid("id")),
        Address.parse(row.getString("address")),
        row.words("topics").map(Topic::valueOf).toSet(),
        row.instant("created_at"),
        row.getTimestamp("failing_since")?.toInstant(),
        row.getBoolean("is_off"),
    )
}

@Repository
class JdbcDeliveries(
    private val jdbc: JdbcClient,
) : Deliveries {
    override fun add(delivery: Delivery) {
        jdbc
            .sql(
                "INSERT INTO delivery (tenant_id, id, webhook_id, event_id, topic, body, people, created_at, " +
                    "next_at, state) " +
                    "VALUES ($TENANT, :id, :webhook, :event, :topic, :body, :people, :created, :next, :state)",
            ).param("id", delivery.id.value)
            .param("webhook", delivery.webhook.value)
            .param("event", delivery.news.event)
            .param("topic", delivery.news.topic.name)
            .param("body", delivery.news.body)
            .param(
                "people",
                delivery.news.people
                    .map { it.value }
                    .toTypedArray(),
            ).param("created", delivery.createdAt.sql())
            .param("next", delivery.nextAt.sql())
            .param("state", delivery.state.name)
            .update()
    }

    override fun of(
        webhook: WebhookId,
        limit: Int,
    ): List<Delivery> =
        jdbc
            .sql("SELECT * FROM delivery WHERE webhook_id = :webhook ORDER BY id DESC LIMIT :limit")
            .param("webhook", webhook.value)
            .param("limit", limit)
            .query { row, _ -> row.toDelivery() }
            .list()

    override fun find(id: DeliveryId): Delivery? =
        jdbc
            .sql("SELECT * FROM delivery WHERE id = :id")
            .param("id", id.value)
            .query { row, _ -> row.toDelivery() }
            .optional()
            .orElse(null)

    override fun claim(
        id: DeliveryId,
        now: Instant,
        until: Instant,
    ): Delivery? =
        jdbc
            .sql(
                "UPDATE delivery SET next_at = :until, attempts = attempts + 1 " +
                    "WHERE id = :id AND state = 'PENDING' AND next_at <= :now RETURNING *",
            ).param("id", id.value)
            .param("now", now.sql())
            .param("until", until.sql())
            .query { row, _ -> row.toDelivery() }
            .optional()
            .orElse(null)

    override fun hurry(
        webhook: WebhookId,
        now: Instant,
    ) {
        jdbc
            .sql("UPDATE delivery SET next_at = :now WHERE webhook_id = :webhook AND state = 'PENDING'")
            .param("webhook", webhook.value)
            .param("now", now.sql())
            .update()
    }

    override fun save(delivery: Delivery) {
        jdbc
            .sql(
                "UPDATE delivery SET state = :state, attempts = :attempts, next_at = :next, outcome = :outcome " +
                    "WHERE id = :id",
            ).param("id", delivery.id.value)
            .param("state", delivery.state.name)
            .param("attempts", delivery.attempts)
            .param("next", delivery.nextAt.sql())
            .param("outcome", delivery.outcome)
            .update()
    }

    override fun removeOlder(than: Instant) {
        jdbc.sql("DELETE FROM delivery WHERE created_at < :than").param("than", than.sql()).update()
    }

    private fun ResultSet.toDelivery() =
        Delivery(
            DeliveryId(uuid("id")),
            WebhookId(uuid("webhook_id")),
            News(
                uuid("event_id"),
                Topic.valueOf(getString("topic")),
                getString("body"),
                words("people").map(ActorId::parse).toSet(),
            ),
            instant("created_at"),
            instant("next_at"),
            DeliveryState.valueOf(getString("state")),
            getInt("attempts"),
            getString("outcome"),
        )
}

@Repository
class JdbcQueue(
    private val jdbc: JdbcClient,
    private val transaction: TenantTransaction,
) : Queue {
    override fun due(
        now: Instant,
        each: Int,
        limit: Int,
    ): List<Due> =
        transaction.executeAcrossTenants(Actor.System) {
            jdbc
                .sql(
                    """
                    SELECT tenant_id, webhook_id, id FROM (
                      SELECT d.tenant_id, d.webhook_id, d.id, d.next_at,
                        row_number() OVER (PARTITION BY d.webhook_id ORDER BY d.next_at, d.id) AS place
                      FROM delivery d JOIN webhook w ON w.tenant_id = d.tenant_id AND w.id = d.webhook_id
                      WHERE d.state = 'PENDING' AND d.next_at <= :now AND NOT w.is_off
                        AND NOT EXISTS (SELECT FROM at_rest r WHERE r.tenant_id = d.tenant_id)
                    ) waiting WHERE place <= :each ORDER BY next_at, id LIMIT :limit
                    """.trimIndent(),
                ).param("now", now.sql())
                .param("each", each)
                .param("limit", limit)
                .query { row, _ ->
                    Due(TenantId(row.uuid("tenant_id")), WebhookId(row.uuid("webhook_id")), DeliveryId(row.uuid("id")))
                }.list()
        }

    override fun tenantsWithOlder(than: Instant): List<TenantId> =
        transaction.executeAcrossTenants(Actor.System) {
            jdbc
                .sql("SELECT DISTINCT tenant_id FROM delivery WHERE created_at < :than")
                .param("than", than.sql())
                .query { row, _ -> TenantId(row.uuid("tenant_id")) }
                .list()
        }
}
