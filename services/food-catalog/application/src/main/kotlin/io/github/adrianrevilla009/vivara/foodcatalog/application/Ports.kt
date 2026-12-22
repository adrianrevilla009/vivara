package io.github.adrianrevilla009.vivara.foodcatalog.application

import io.github.adrianrevilla009.vivara.foodcatalog.domain.Barcode
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodId
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.time.Instant

/** Runs work in one transaction that sees global foods and those of one person in one tenant. */
interface Work {
    fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T

    /** Runs work that may write global foods. */
    fun <T : Any> asPlatform(work: () -> T): T
}

/** Runs a command once per key, unless it refuses; call it inside [Work]. */
fun interface CommandLog {
    fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String>
}

/** Every food the transaction may see. */
interface Foods {
    /** Best match first. */
    fun search(
        text: SearchText,
        limit: Int,
    ): List<Food>

    fun find(id: FoodId): Food?

    /** An own food comes before a global one. */
    fun withBarcode(barcode: Barcode): Food?
}

interface OwnFoods {
    fun add(food: Food)

    fun remove(id: FoodId)

    /** How many foods [author] added in the tenant of the transaction. */
    fun count(author: ActorId): Int
}

fun interface GlobalFoods {
    /** Adds foods and replaces those of an older load; returns how many it wrote. */
    fun put(
        foods: List<Food>,
        loadedAt: Instant,
    ): Int
}

/** Tells the audit log what changed for a whole tenant. */
fun interface Trail {
    fun record(
        tenant: TenantId,
        actor: Actor,
        action: String,
        food: FoodId,
    )
}
