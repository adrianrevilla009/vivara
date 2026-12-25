package io.github.adrianrevilla009.vivara.integration.application

import io.github.adrianrevilla009.vivara.integration.domain.ApiKey
import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.integration.domain.Grant
import io.github.adrianrevilla009.vivara.integration.domain.KeyName
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.temporal.ChronoUnit
import java.util.UUID

/** A key and, this once, its secret. */
class NewKey(
    val id: ApiKeyId,
    val secret: String,
)

class ManageKeys(
    private val work: Work,
    private val log: CommandLog,
    private val keys: ApiKeys,
    private val accounts: KeyAccounts,
    private val trail: Trail,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun all(context: RequestContext): Outcome<Refusal, List<ApiKey>> =
        context.ifAllowed { Outcome.success(work.run(context.tenantId) { keys.all() }) }

    /** The same request again, after a lost answer, returns the same key and secret. */
    fun create(
        context: RequestContext,
        key: IdempotencyKey,
        name: KeyName,
        grants: Set<Grant>,
    ): Outcome<Refusal, NewKey> =
        context.ifAllowed {
            val saved = work.runAlone(context.tenantId) { save(context, key, name, grants) }
            when (saved) {
                is Outcome.Failure -> {
                    saved
                }

                is Outcome.Success -> {
                    find(context.tenantId, saved.value)?.let { open(context.tenantId, it) }
                        ?: refused(Refusal.NOT_FOUND)
                }
            }
        }

    private fun find(
        tenant: TenantId,
        id: ApiKeyId,
    ): ApiKey? = work.run(tenant) { listOfNotNull(keys.all().find { it.id == id }) }.firstOrNull()

    /** After the commit: an account without a key would be one that nobody can end. */
    private fun open(
        tenant: TenantId,
        key: ApiKey,
    ): Outcome<Refusal, NewKey> {
        val secret = accounts.open(tenant, key)
        // Others may have ended the key or suspended the tenant meanwhile, and found no account to close.
        return when {
            find(tenant, key.id) == null -> {
                accounts.close(key.id)
                refused(Refusal.NOT_FOUND)
            }

            work.run(tenant) { keys.areAtRest() } -> {
                accounts.allow(key.id, isAllowed = false)
                refused(Refusal.NOT_ALLOWED)
            }

            else -> {
                Outcome.success(NewKey(key.id, secret))
            }
        }
    }

    private fun save(
        context: RequestContext,
        key: IdempotencyKey,
        name: KeyName,
        grants: Set<Grant>,
    ): Outcome<Refusal, ApiKeyId> {
        val same = Fingerprint.of(context.actor, "api-key", "$name", grants.map { it.name }.sorted().joinToString())
        return log
            .once(context.tenantId, key, same) {
                // The token of an administrator outlives a suspension by some minutes.
                if (keys.areAtRest()) return@once refused(Refusal.NOT_ALLOWED)
                if (keys.all().size >= ApiKey.MOST) return@once refused(Refusal.TOO_MANY)
                val new = ApiKey(ApiKeyId(ids.next()), name, grants, time.now().truncatedTo(ChronoUnit.MILLIS))
                keys.add(new)
                val details = mapOf("name" to "$name", "permissions" to grants.joinToString { "${it.permission}" })
                trail.record(context.tenantId, context.actor, "api-key.created", "api-key" to "${new.id}", details)
                Outcome.success("${new.id}")
            }.map { ApiKeyId(UUID.fromString(it)) }
    }

    /** Tokens that a program already has work for five more minutes at most. */
    fun end(
        context: RequestContext,
        id: ApiKeyId,
    ): Outcome<Refusal, Unit> =
        context.ifAllowed {
            if (find(context.tenantId, id) == null) {
                refused(Refusal.NOT_FOUND)
            } else {
                // Outside a transaction, which would hold a connection while Keycloak is slow.
                accounts.close(id)
                work.run(context.tenantId) {
                    if (keys.remove(id)) {
                        trail.record(context.tenantId, context.actor, "api-key.ended", "api-key" to "$id", emptyMap())
                    }
                    Outcome.success(Unit)
                }
            }
        }

    /** A tenant was suspended or is back. */
    fun follow(
        tenant: TenantId,
        isActive: Boolean,
    ) {
        val all =
            work.runAlone(tenant) {
                keys.rest(!isActive)
                keys.all()
            }
        all.forEach { accounts.allow(it.id, isActive) }
    }
}
