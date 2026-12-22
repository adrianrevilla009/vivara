package io.github.adrianrevilla009.vivara.nutrition.application

import io.github.adrianrevilla009.vivara.nutrition.domain.Entry
import io.github.adrianrevilla009.vivara.nutrition.domain.EntryId
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Measure
import io.github.adrianrevilla009.vivara.nutrition.domain.Nutrients
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.nutrition.domain.Totals
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.time.Instant
import java.time.LocalDate

/** Runs work in one transaction. */
interface Work {
    /** Sees what [person] keeps in [tenant]. */
    fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T

    /** Sees what belongs to [person] whatever the tenant, which is their consent. */
    fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T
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

/** A food as the catalog has it now. */
data class CatalogFood(
    val id: FoodId,
    val name: String,
    val brand: String?,
    val measure: Measure,
    val perBase: Nutrients,
    /** How much of [measure] one serving is, by label, such as "slice". */
    val servings: Map<String, Quantity>,
)

fun interface Catalog {
    /** Null when the caller may not see it or it does not exist. Asks another service: call it outside [Work]. */
    fun find(id: FoodId): CatalogFood?
}

/** The diary of the person in the transaction. */
interface Diary {
    /**
     * Makes changes of one day wait for each other until the transaction ends, so
     * that totals are right. Returns the new revision of the day; a refused
     * change leaves a gap, which harms nobody.
     */
    fun open(date: LocalDate): Long

    /** In the order they were logged. */
    fun on(date: LocalDate): List<Entry>

    fun find(id: EntryId): Entry?

    fun add(entries: List<Entry>)

    fun replace(entry: Entry)

    fun remove(id: EntryId)
}

/** Whether people agreed that we keep data about their health. */
interface Consents {
    /** The version of the text the person in the transaction agreed to; null when they did not. */
    fun agreedTo(): Int?

    /** Takes null for a no. Changes nothing when something newer is known. */
    fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    )
}

/** A day after a change, with everything a reader needs to replace what it had. */
data class DayChanged(
    val tenant: TenantId,
    val person: ActorId,
    val date: LocalDate,
    /** Grows with every change of the day; the highest is the truth. */
    val revision: Long,
    val entries: Int,
    val totals: Totals,
    val at: Instant,
)

/** Tells the audit log who read health data of whom; never what it says. */
fun interface Trail {
    fun read(
        tenant: TenantId,
        reader: Actor,
        person: ActorId,
    )
}

fun interface DiaryEvents {
    fun changed(day: DayChanged)
}
