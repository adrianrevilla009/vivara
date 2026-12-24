package io.github.adrianrevilla009.vivara.platform.persistence

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.transaction.support.TransactionOperations

/**
 * Runs work in one transaction that sees the rows of one tenant, of one
 * person or, explicitly, of all tenants. The choice is stored in
 * transaction-local settings that row-level security policies read, so it can
 * never leak to the next user of a pooled connection.
 */
class TenantTransaction(
    private val transactions: TransactionOperations,
    private val jdbc: JdbcOperations,
) {
    fun <T : Any> execute(
        tenant: TenantId,
        work: () -> T,
    ): T = run(Scope(tenant), work)

    /**
     * Sees what [execute] sees and, in tables whose policy asks for both, only the
     * rows of [person] in that tenant.
     */
    fun <T : Any> execute(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T = run(Scope(tenant, person = person.toString()), work)

    /**
     * Sees the rows of [person] in tables whose policy allows it, whatever their
     * tenant; writes as the platform. A table of personal data needs a policy on
     * the person: the usual one on the tenant would show everybody's rows.
     */
    fun <T : Any> executeAs(
        person: ActorId,
        work: () -> T,
    ): T = run(Scope(TenantId.PLATFORM, person = person.toString()), work)

    /**
     * Sees the rows of [person] in every tenant, in tables that called `allow_whole_person`:
     * for the export and the erasure of a person's data, and nothing else.
     */
    fun <T : Any> executeAsWholePerson(
        person: ActorId,
        work: () -> T,
    ): T = run(Scope(TenantId.PLATFORM, person = person.toString(), wholePerson = "on"), work)

    /** Reads every tenant where the policy allows it. The caller audits it, for the platform tenant. */
    fun <T : Any> executeAcrossTenants(
        @Suppress("UNUSED_PARAMETER", "UnusedParameter") operator: Actor.Operator, // proves who asks
        work: () -> T,
    ): T = run(Scope(TenantId.PLATFORM, allTenants = "on"), work)

    /**
     * The same for a scheduler that has to know which tenants have work. Read what is
     * needed to find them, then change each one in its own [execute].
     */
    fun <T : Any> executeAcrossTenants(
        @Suppress("UNUSED_PARAMETER", "UnusedParameter") system: Actor.System, // never a person's request
        work: () -> T,
    ): T = run(Scope(TenantId.PLATFORM, allTenants = "on"), work)

    private fun <T : Any> run(
        scope: Scope,
        work: () -> T,
    ): T =
        checkNotNull(
            transactions.execute {
                val current = jdbc.queryForObject(CURRENT, String::class.java).orEmpty()
                check(current == UNBOUND || current == scope.key) {
                    "A transaction cannot switch from one tenant or person to another"
                }
                jdbc.queryForMap(BIND, scope.tenant.toString(), scope.person, scope.allTenants, scope.wholePerson)
                work()
            },
        )

    private data class Scope(
        val tenant: TenantId,
        val person: String = "",
        val allTenants: String = "",
        val wholePerson: String = "",
    ) {
        val key = "$tenant/$person/$allTenants/$wholePerson"
    }

    private companion object {
        const val UNBOUND = "///"
        const val CURRENT =
            "SELECT concat_ws('/', coalesce(current_setting('app.tenant_id', true), ''), " +
                "coalesce(current_setting('app.person_id', true), ''), " +
                "coalesce(current_setting('app.all_tenants', true), ''), " +
                "coalesce(current_setting('app.whole_person', true), ''))"
        const val BIND =
            "SELECT set_config('app.tenant_id', ?, true) AS tenant, set_config('app.person_id', ?, true) AS person, " +
                "set_config('app.all_tenants', ?, true) AS all_tenants, " +
                "set_config('app.whole_person', ?, true) AS whole_person"
    }
}
