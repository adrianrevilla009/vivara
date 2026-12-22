package io.github.adrianrevilla009.vivara.nutrition.application

import io.github.adrianrevilla009.vivara.nutrition.domain.Content
import io.github.adrianrevilla009.vivara.nutrition.domain.Entry
import io.github.adrianrevilla009.vivara.nutrition.domain.EntryId
import io.github.adrianrevilla009.vivara.nutrition.domain.Meal
import io.github.adrianrevilla009.vivara.nutrition.domain.Totals
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Instant
import java.time.LocalDate

/** What a diary is made of. */
data class Book(
    val diary: Diary,
    val consents: Consents,
    val events: DiaryEvents,
    val trail: Trail,
    val targets: Targets,
    val recipes: Recipes,
)

/** Everything a person does with their own diary. */
class KeepDiary(
    private val work: Work,
    private val log: CommandLog,
    private val catalog: Catalog,
    private val book: Book,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)
    private val diary = book.diary

    fun day(
        context: RequestContext,
        date: LocalDate,
    ): Day =
        work.within(context) {
            val entries = diary.on(date)
            book.trail.read(context.tenantId, context.actor, context.person)
            Day(date, entries, Totals.of(entries), book.targets.on(date), book.consents.allowKeeping())
        }

    fun log(
        context: RequestContext,
        key: IdempotencyKey,
        date: LocalDate,
        meal: Meal,
        intake: Intake,
    ): Outcome<Refusal, EntryId> {
        // Opened inside: a repeated request gets its first answer although the catalog is down or the food gone.
        val answer = runCatching { contentOf(intake) }
        return once(context, key, Fingerprint.of(context.actor, "log", "$date", "$meal", "$intake")) {
            val found = answer.getOrThrow() ?: book.recipes.dishOf(intake as Intake.Dish)
            found.flatMap { content ->
                val entry = Entry(EntryId(ids.next()), date, meal, content, time.now())
                add(context, date) { listOf(entry) }.map { "${entry.id}" }
            }
        }.map(EntryId::parse)
    }

    /** Null for a recipe, which is ours and read inside the transaction. */
    private fun contentOf(intake: Intake): Outcome<Refusal, Content>? =
        when (intake) {
            is Intake.Quick -> Outcome.success(intake.content)
            is Intake.Food -> catalog.foodOf(intake)
            is Intake.Dish -> null
        }

    /** Returns how many entries were added. */
    fun copy(
        context: RequestContext,
        key: IdempotencyKey,
        to: LocalDate,
        copy: Copy,
    ): Outcome<Refusal, Int> =
        once(context, key, Fingerprint.of(context.actor, "copy", "$to", "$copy")) {
            add(context, to) {
                diary
                    .on(copy.from)
                    .filter { copy.meal == null || it.meal == copy.meal }
                    .map { it.copy(EntryId(ids.next()), to, copy.asMeal ?: it.meal, loggedAt = time.now()) }
            }.map { "$it" }
        }.map(String::toInt)

    fun change(
        context: RequestContext,
        id: EntryId,
        change: Change,
    ): Outcome<Refusal, Unit> =
        withEntry(context, id, needsConsent = true) { entry ->
            entry.content
                .changed(change)
                ?.let { Outcome.success(diary.replace(entry.copy(meal = change.meal, content = it))) }
                ?: Outcome.failure(Refusal.WRONG_AMOUNT)
        }

    /** Allowed without the consent too: people can always take their data back. */
    fun remove(
        context: RequestContext,
        id: EntryId,
    ): Outcome<Refusal, Unit> = withEntry(context, id, needsConsent = false) { Outcome.success(diary.remove(it.id)) }

    private fun once(
        context: RequestContext,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String> =
        work.within(context) {
            log.once(context.tenantId, key, fingerprint) {
                if (book.consents.allowKeeping()) command() else Outcome.failure(Refusal.NO_CONSENT)
            }
        }

    /** Returns how many there were. */
    private fun add(
        context: RequestContext,
        date: LocalDate,
        entries: () -> List<Entry>,
    ): Outcome<Refusal, Int> =
        changing(context, date) {
            val new = entries()
            if (diary.on(date).size + new.size > MOST_PER_DAY) {
                Outcome.failure(Refusal.DAY_FULL)
            } else {
                diary.add(new)
                Outcome.success(new.size)
            }
        }

    private fun withEntry(
        context: RequestContext,
        id: EntryId,
        needsConsent: Boolean,
        command: (Entry) -> Outcome<Refusal, Unit>,
    ): Outcome<Refusal, Unit> =
        work.within(context) {
            val date = diary.find(id)?.date
            when {
                date == null -> {
                    Outcome.failure(Refusal.NOT_FOUND)
                }

                needsConsent && !book.consents.allowKeeping() -> {
                    Outcome.failure(Refusal.NO_CONSENT)
                }

                else -> {
                    changing(context, date) {
                        // Read again: it may have changed or gone while this request waited for the day.
                        diary.find(id)?.let(command) ?: Outcome.failure(Refusal.NOT_FOUND)
                    }
                }
            }
        }

    private fun <T> changing(
        context: RequestContext,
        date: LocalDate,
        command: () -> Outcome<Refusal, T>,
    ): Outcome<Refusal, T> {
        val revision = diary.open(date)
        val result = command()
        if (result is Outcome.Success) {
            val entries = diary.on(date)
            val totals = Totals.of(entries)
            book.events.changed(
                DayChanged(context.tenantId, context.person, date, revision, entries.size, totals, time.now()),
            )
        }
        return result
    }

    companion object {
        const val MOST_PER_DAY = 100
    }
}

/** The text about health data people must have agreed to. Raise it with `Purpose.HEALTH_DATA` of identity. */
const val CONSENT_VERSION = 1

/** Whether we may keep something new about the health of the person in the transaction. */
internal fun Consents.allowKeeping() = agreedTo()?.let { it >= CONSENT_VERSION } ?: false

/** Remembers what people agreed to in the identity service. */
class FollowConsents(
    private val work: Work,
    private val consents: Consents,
) {
    /** Takes the version of the text somebody agreed to, or null when they said no. */
    fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    ) = work.asPerson(person) { consents.record(person, version, at) }
}

/** The signed-in person. Only people call this service, so anything else is a programming error. */
internal val RequestContext.person: ActorId get() = (actor as Actor.User).id

internal fun <T : Any> Work.within(
    context: RequestContext,
    work: () -> T,
): T = run(context.tenantId, context.person, work)
