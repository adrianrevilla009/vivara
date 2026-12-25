package io.github.adrianrevilla009.vivara.platform.privacy

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowCallbackHandler
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate

/**
 * [PersonalData] in PostgreSQL. Each query of [export] names the person as `:person` and returns one
 * JSON column. [asPerson] opens a transaction that sees the person's rows in every tenant.
 */
class PersonalQueries(
    jdbc: JdbcOperations,
    private val asPerson: (ActorId, () -> Unit) -> Unit,
    private val export: Map<String, String>,
) : PersonalData {
    private val named = NamedParameterJdbcTemplate(jdbc)

    /** Without a size the driver reads a whole result into memory first, and some people have a long history. */
    private val few =
        (jdbc as? JdbcTemplate)?.dataSource?.let { source ->
            NamedParameterJdbcTemplate(JdbcTemplate(source).apply { fetchSize = AT_ONCE })
        } ?: named

    override fun export(
        person: ActorId,
        row: (section: String, json: String) -> Unit,
    ) = asPerson(person) {
        export.forEach { (section, sql) ->
            few.query(sql, person.asParameter(), RowCallbackHandler { row(section, it.getString(1)) })
        }
    }

    internal fun change(
        person: ActorId,
        statements: List<String>,
        after: () -> Unit,
    ) = asPerson(person) {
        statements.forEach { named.update(it, person.asParameter()) }
        after()
    }

    internal fun tenants(
        person: ActorId,
        sql: String,
    ): List<TenantId> {
        val found = mutableListOf<TenantId>()
        asPerson(person) { named.query(sql, person.asParameter()) { found += TenantId.parse(it.getString(1)) } }
        return found
    }

    private fun ActorId.asParameter() = mapOf("person" to value)

    private companion object {
        const val AT_ONCE = 500
    }
}

/**
 * What a service does before it erases, in transactions of its own: whoever is still there [leave]s
 * the tenants that the query [tenants] finds, so that others get to know and seats become free.
 */
class Farewell(
    val tenants: String,
    val leave: (TenantId, ActorId) -> Unit,
)

/** [queries], and the statements that [erase] a person, which name them as `:person` too. */
class PersonalTables(
    private val queries: PersonalQueries,
    private val publish: (PrivacyMessage) -> Unit,
    private val erase: List<String>,
    private val farewell: Farewell? = null,
) : ErasableData,
    PersonalData by queries {
    override fun erase(
        person: ActorId,
        answer: PrivacyMessage,
    ) {
        farewell?.let { all -> queries.tenants(person, all.tenants).forEach { all.leave(it, person) } }
        queries.change(person, erase) { publish(answer) }
    }
}
