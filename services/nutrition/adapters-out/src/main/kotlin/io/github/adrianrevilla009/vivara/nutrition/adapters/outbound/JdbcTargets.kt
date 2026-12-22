package io.github.adrianrevilla009.vivara.nutrition.adapters.outbound

import io.github.adrianrevilla009.vivara.nutrition.application.Targets
import io.github.adrianrevilla009.vivara.nutrition.domain.DailyGoal
import io.github.adrianrevilla009.vivara.nutrition.domain.Target
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.LocalDate

/** Tenant and person come from the transaction, which the policy of the table compares with. */
@Repository
class JdbcTargets(
    private val jdbc: JdbcClient,
) : Targets {
    override fun on(date: LocalDate): Target? =
        jdbc
            .sql(
                "SELECT valid_from, nutrients FROM target WHERE valid_from <= :date AND nutrients IS NOT NULL " +
                    "AND (tenant_id, person_id) = ($OWNER) ORDER BY valid_from DESC LIMIT 1",
            ).param("date", date)
            .query { row, _ ->
                val goal = DailyGoal.of(nutrientsOf(row.getString("nutrients")).amounts)
                Target(row.getObject("valid_from", LocalDate::class.java), goal.stored())
            }.optional()
            .orElse(null)

    override fun put(
        from: LocalDate,
        goal: DailyGoal?,
    ): Long? =
        jdbc
            .sql(if (goal == null) REMOVE else SET)
            .param("from", from)
            .param("nutrients", goal?.nutrients?.toJson())
            .query(Long::class.java)
            .optional()
            .orElse(null)

    private companion object {
        val SET =
            """
            INSERT INTO target (tenant_id, person_id, valid_from, revision, nutrients)
            VALUES ($OWNER, :from, 1, :nutrients::jsonb)
            ON CONFLICT (tenant_id, person_id, valid_from)
            DO UPDATE SET revision = target.revision + 1, nutrients = excluded.nutrients
            RETURNING revision
            """.trimIndent()
        const val REMOVE =
            "UPDATE target SET revision = revision + 1, nutrients = NULL WHERE valid_from = :from " +
                "AND nutrients IS NOT NULL AND (tenant_id, person_id) = ($OWNER) RETURNING revision"
    }
}
