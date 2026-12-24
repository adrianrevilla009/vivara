package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import io.github.adrianrevilla009.vivara.integration.application.ApiKeys
import io.github.adrianrevilla009.vivara.integration.domain.ApiKey
import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.integration.domain.Grant
import io.github.adrianrevilla009.vivara.integration.domain.KeyName
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

@Repository
class JdbcKeys(
    private val jdbc: JdbcClient,
) : ApiKeys {
    override fun all(): List<ApiKey> =
        jdbc
            .sql("SELECT id, name, grants, created_at FROM api_key ORDER BY id")
            .query { row, _ ->
                ApiKey(
                    ApiKeyId(row.uuid("id")),
                    KeyName(row.getString("name")),
                    row.words("grants").map(Grant::valueOf).toSet(),
                    row.instant("created_at"),
                )
            }.list()

    override fun add(key: ApiKey) {
        jdbc
            .sql(
                "INSERT INTO api_key (tenant_id, id, name, grants, created_at) " +
                    "VALUES ($TENANT, :id, :name, :grants, :created)",
            ).param("id", key.id.value)
            .param("name", "${key.name}")
            .param("grants", key.grants.map { it.name }.toTypedArray())
            .param("created", key.createdAt.sql())
            .update()
    }

    override fun remove(id: ApiKeyId): Boolean =
        jdbc.sql("DELETE FROM api_key WHERE id = :id").param("id", id.value).update() == 1

    override fun areAtRest(): Boolean = jdbc.sql("SELECT count(*) FROM at_rest").query(Int::class.java).single() > 0

    override fun rest(isAtRest: Boolean) {
        val sql =
            if (isAtRest) {
                "INSERT INTO at_rest (tenant_id) VALUES ($TENANT) ON CONFLICT DO NOTHING"
            } else {
                "DELETE FROM at_rest"
            }
        jdbc.sql(sql).update()
    }
}
