package io.github.adrianrevilla009.vivara.foodcatalog.application

import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodFacts
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodId
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Origin
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource

/** Lets staff add foods the whole tenant sees. */
val FOODS_MANAGE = Permission("foods:manage")

enum class Refusal { NOT_ALLOWED, NOT_FOUND, LIMIT_REACHED, KEY_REUSED }

/** Foods people add because the catalog lacks them. */
class ManageOwnFoods(
    private val work: Work,
    private val log: CommandLog,
    private val foods: Foods,
    private val own: OwnFoods,
    private val trail: Trail,
    time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun add(
        context: RequestContext,
        key: IdempotencyKey,
        facts: FoodFacts,
        shared: Boolean,
    ): Outcome<Refusal, FoodId> {
        if (shared && FOODS_MANAGE !in context.permissions) return Outcome.failure(Refusal.NOT_ALLOWED)
        val fingerprint = Fingerprint.of(context.actor, "add-food", "$facts", "$shared")
        return work.within(context) {
            log
                .once(context.tenantId, key, fingerprint) {
                    if (own.count(context.person) >= MOST_PER_PERSON) {
                        Outcome.failure(Refusal.LIMIT_REACHED)
                    } else {
                        Outcome.success("${store(context, facts, shared)}")
                    }
                }.map(FoodId::parse)
        }
    }

    private fun store(
        context: RequestContext,
        facts: FoodFacts,
        shared: Boolean,
    ): FoodId {
        val id = FoodId(ids.next())
        own.add(Food(id, facts, Origin.Own(context.tenantId, context.person, shared)))
        if (shared) trail.record(context.tenantId, context.actor, "food.shared", id)
        return id
    }

    /** Removes an own food; diaries keep what was logged with it. */
    fun remove(
        context: RequestContext,
        id: FoodId,
    ): Outcome<Refusal, Unit> =
        work.within(context) {
            val origin = foods.find(id)?.origin
            when {
                origin == null -> {
                    Outcome.failure(Refusal.NOT_FOUND)
                }

                origin !is Origin.Own || (origin.shared && FOODS_MANAGE !in context.permissions) -> {
                    Outcome.failure(Refusal.NOT_ALLOWED)
                }

                else -> {
                    own.remove(id)
                    if (origin.shared) trail.record(context.tenantId, context.actor, "food.removed", id)
                    Outcome.success(Unit)
                }
            }
        }

    companion object {
        /** Far more than anybody needs; it keeps one person from slowing the search of a tenant. */
        const val MOST_PER_PERSON = 1_000
    }
}
