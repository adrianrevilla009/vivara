package io.github.adrianrevilla009.vivara.photoanalysis.domain

/** How many analyses a tenant has in a calendar month (UTC), by the plan it pays. */
enum class Plan(
    val perMonth: Int,
) {
    STARTER(perMonth = 100),
    GROWTH(perMonth = 2_000),

    /** Fair use: every model takes time or money. */
    UNLIMITED(perMonth = 20_000),
}

/** What was used so far. */
data class Usage(
    val personToday: Int,
    val tenantThisMonth: Int,
)

/** What may be used. The day's limit keeps one person from using up what the whole tenant has. */
data class Allowance(
    val plan: Plan,
    val usage: Usage,
) {
    val leftToday get() = (PER_PERSON_AND_DAY - usage.personToday).coerceAtLeast(0)
    val leftThisMonth get() = (plan.perMonth - usage.tenantThisMonth).coerceAtLeast(0)
    val isSpent get() = leftToday == 0 || leftThisMonth == 0

    companion object {
        const val PER_PERSON_AND_DAY = 30
    }
}
