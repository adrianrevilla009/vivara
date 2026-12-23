package io.github.adrianrevilla009.vivara.billing.domain

import java.time.Duration
import java.time.Instant

enum class EntryKind {
    GRANT,
    SPEND,

    /** A spent credit came back. */
    REFUND,
    EXPIRE,

    /** Taken away because the money was paid back. */
    REVOKE,
}

/** One line of the ledger. Lines are only ever added; the sum of [credits] is what is left. */
data class Entry(
    val lot: LotId,
    val kind: EntryKind,
    /** Positive when credits come, negative when they go. */
    val credits: Int,
    /** What it was for: an invoice, a booking, a purchase or the person who gave them. */
    val reason: String,
)

data class Lot(
    val id: LotId,
    val left: Int,
    val expiresAt: Instant?,
) {
    fun isOpen(now: Instant) = left > 0 && (expiresAt == null || now < expiresAt)
}

/** What a change of the wallet adds to the books: lines, and lots that did not exist. */
data class Posting(
    val entries: List<Entry>,
    val lots: List<Lot> = emptyList(),
)

/** The credits of one person in one tenant. Whoever changes it holds the lock of the person. */
class Wallet(
    private val lots: List<Lot>,
) {
    fun balance(now: Instant): Int = lots.filter { it.isOpen(now) }.sumOf { it.left }

    /** Takes what expires first. Null when there is not enough. */
    fun spend(
        credits: Int,
        reason: String,
        now: Instant,
    ): Posting? {
        require(credits > 0) { "Nothing to spend" }
        if (balance(now) < credits) return null
        var open = credits
        val entries =
            lots.filter { it.isOpen(now) }.sortedBy { it.expiresAt ?: Instant.MAX }.mapNotNull { lot ->
                val taken = minOf(open, lot.left)
                open -= taken
                Entry(lot.id, EntryKind.SPEND, -taken, reason).takeIf { taken > 0 }
            }
        return Posting(entries)
    }

    /** Brings back what [spent] took. Credits whose time has run out since get some days more, as [fresh] lots. */
    fun refund(
        spent: List<Entry>,
        reason: String,
        now: Instant,
        fresh: () -> LotId,
    ): Posting {
        val (inTime, late) = spent.partition { entry -> lots.first { it.id == entry.lot }.isValid(now) }
        val lot = if (late.isEmpty()) null else Lot(fresh(), 0, now + TIME_TO_USE_AGAIN)
        val back = inTime.map { Entry(it.lot, EntryKind.REFUND, -it.credits, reason) }
        val again = lot?.let { Entry(it.id, EntryKind.REFUND, -late.sumOf(Entry::credits), reason) }
        return Posting(back + listOfNotNull(again), listOfNotNull(lot))
    }

    private fun Lot.isValid(now: Instant) = expiresAt == null || now < expiresAt

    /** Writes off what nobody used in time. */
    fun expire(now: Instant): Posting =
        Posting(
            lots
                .filter { it.left > 0 && !it.isValid(now) }
                .map { Entry(it.id, EntryKind.EXPIRE, -it.left, "expired") },
        )

    /** Takes away what is left of a lot. */
    fun revoke(
        lot: LotId,
        reason: String,
    ): Posting =
        Posting(
            lots.filter { it.id == lot && it.left > 0 }.map { Entry(lot, EntryKind.REVOKE, -it.left, reason) },
        )

    companion object {
        val TIME_TO_USE_AGAIN: Duration = Duration.ofDays(14)

        fun grant(
            lot: LotId,
            credits: Int,
            expiresAt: Instant?,
            reason: String,
        ): Posting {
            require(credits > 0) { "Nothing to grant" }
            return Posting(listOf(Entry(lot, EntryKind.GRANT, credits, reason)), listOf(Lot(lot, 0, expiresAt)))
        }
    }
}
