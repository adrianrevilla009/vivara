package io.github.adrianrevilla009.vivara.platform.persistence

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.transaction.support.TransactionOperations

/**
 * Runs work in one transaction that sees a single tenant's rows. The tenant
 * is a transaction-local setting that row-level security policies read, so it
 * can never leak to the next user of a pooled connection.
 */
class TenantTransaction(
    private val transactions: TransactionOperations,
    private val jdbc: JdbcOperations,
) {
    fun <T : Any> execute(
        tenant: TenantId,
        work: () -> T,
    ): T =
        checkNotNull(
            transactions.execute {
                val current = jdbc.queryForObject(CURRENT, String::class.java).orEmpty()
                check(current.isEmpty() || current == tenant.toString()) {
                    "A transaction cannot switch from one tenant to another"
                }
                jdbc.queryForObject(BIND, String::class.java, tenant.toString())
                work()
            },
        )

    private companion object {
        const val CURRENT = "SELECT coalesce(current_setting('app.tenant_id', true), '')"
        const val BIND = "SELECT set_config('app.tenant_id', ?, true)"
    }
}
