package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import io.github.adrianrevilla009.vivara.billing.domain.Offer
import io.github.adrianrevilla009.vivara.billing.domain.Subscription
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionRef
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** The tenant of the transaction, which the policies of the tables compare with too. */
internal const val TENANT = "current_setting('app.tenant_id')::uuid"

internal fun ResultSet.uuid(column: String): UUID = getObject(column, UUID::class.java)

internal fun ResultSet.uuidOrNull(column: String): UUID? = getObject(column, UUID::class.java)

internal fun ResultSet.intOrNull(column: String): Int? = getInt(column).takeUnless { wasNull() }

internal fun ResultSet.instant(column: String): Instant = getTimestamp(column).toInstant()

internal fun ResultSet.instantOrNull(column: String): Instant? = getTimestamp(column)?.toInstant()

internal fun Instant.sql(): Timestamp = Timestamp.from(this)

internal fun ResultSet.offer(): Offer =
    when (getString("kind")) {
        "PACK" -> Offer.Pack(getInt("credits"), getInt("valid_days"))
        else -> Offer.Membership(intOrNull("credits"))
    }

internal fun Offer.columns(): Map<String, Any?> =
    when (this) {
        is Offer.Pack -> mapOf("kind" to "PACK", "credits" to credits, "days" to validDays)
        is Offer.Membership -> mapOf("kind" to "MEMBERSHIP", "credits" to monthlyCredits, "days" to null)
    }

internal fun ResultSet.subscription() =
    Subscription(
        SubscriptionRef(getString("subscription")),
        SubscriptionStatus.valueOf(getString("status")),
        getBoolean("ending"),
        instantOrNull("period_end"),
    )

internal fun Subscription.columns(): Map<String, Any?> =
    mapOf("ref" to ref.value, "status" to status.name, "ending" to ending, "end" to periodEnd?.sql())
