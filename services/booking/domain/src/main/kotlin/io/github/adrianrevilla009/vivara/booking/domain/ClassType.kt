package io.github.adrianrevilla009.vivara.booking.domain

import java.time.Duration
import java.time.Instant

/** When people may book and cancel, how many wait, and what a seat costs. */
data class BookingRules(
    /** Booking opens this long before the class. */
    val opensBefore: Duration,
    /** Cancelling later than this before the class counts as a strike. */
    val cancelBefore: Duration,
    val waitlist: Int,
    /** Zero for a class that costs nothing. */
    val credits: Int = 0,
) {
    init {
        require(opensBefore in Duration.ofHours(1)..LONGEST_WINDOW) { "Booking opens 1 hour to 28 days before" }
        require(cancelBefore in Duration.ZERO..LONGEST_NOTICE) { "Cancelling is free until 0 to 72 hours before" }
        require(waitlist in 0..LONGEST_WAITLIST) { "0 to $LONGEST_WAITLIST people can wait" }
        require(credits in 0..DEAREST) { "A class costs 0 to $DEAREST credits" }
    }

    fun opensAt(start: Instant): Instant = start - opensBefore

    fun freeUntil(start: Instant): Instant = start - cancelBefore

    companion object {
        /** As far as sessions exist ahead of time. */
        val LONGEST_WINDOW: Duration = Duration.ofDays(28)
        val LONGEST_NOTICE: Duration = Duration.ofHours(72)
        const val LONGEST_WAITLIST = 100
        const val DEAREST = 20
    }
}

/** A kind of class, such as CrossFit or open gym. */
data class ClassType(
    val id: ClassTypeId,
    val name: Label,
    val length: Duration,
    val capacity: Capacity,
    val rules: BookingRules,
) {
    init {
        require(length in SHORTEST..LONGEST) { "A class lasts 5 minutes to 12 hours" }
    }

    companion object {
        val SHORTEST: Duration = Duration.ofMinutes(5)
        val LONGEST: Duration = Duration.ofHours(12)
    }
}

/** What holds for every booking in the tenant. */
data class Policy(
    /** How many classes ahead one person may book or wait for. */
    val mostUpcoming: Int,
    /** So many strikes in [STRIKES_COUNT_FOR] stop a person from booking; zero turns it off. */
    val strikes: Int,
) {
    init {
        require(mostUpcoming in 1..MOST) { "One person books 1 to $MOST classes ahead" }
        require(strikes in 0..MOST) { "0 to $MOST strikes" }
    }

    fun isBarred(count: Int) = strikes in 1..count

    companion object {
        const val MOST = 100
        val STRIKES_COUNT_FOR: Duration = Duration.ofDays(30)
        val DEFAULT = Policy(mostUpcoming = 10, strikes = 3)
    }
}
