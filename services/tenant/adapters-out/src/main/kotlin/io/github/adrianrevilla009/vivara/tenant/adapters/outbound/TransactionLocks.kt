package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import org.springframework.jdbc.UncategorizedSQLException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** Locks on a name, held until the transaction ends. Unlike row locks they also work before the row exists. */
@Component
class TransactionLocks(
    private val jdbc: JdbcClient,
) {
    /** Whoever waits holds a connection, so the wait is short and ends with [busy] as a temporary problem. */
    fun take(
        name: String,
        busy: String,
    ) {
        jdbc.sql("SET LOCAL lock_timeout = '3s'").update()
        try {
            jdbc
                .sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")
                .param(name)
                .query()
                .listOfRows()
        } catch (failure: UncategorizedSQLException) {
            if (failure.sqlException?.sqlState != LOCK_NOT_AVAILABLE) throw failure
            throw PlatformException(PlatformErrors.UNAVAILABLE, busy, cause = failure)
        }
    }

    private companion object {
        const val LOCK_NOT_AVAILABLE = "55P03"
    }
}
