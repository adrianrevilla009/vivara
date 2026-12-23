package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.Consents
import io.github.adrianrevilla009.vivara.photoanalysis.application.Plans
import io.github.adrianrevilla009.vivara.photoanalysis.application.UsageBook
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Plan
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Usage
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@Repository
class JdbcUsageBook(
    private val jdbc: JdbcClient,
    private val transaction: TenantTransaction,
) : UsageBook {
    override fun open(
        person: ActorId,
        day: LocalDate,
    ): Usage {
        val month = YearMonth.from(day)
        add(month, used = 0, spent = 0)
        jdbc
            .sql("SELECT used FROM usage_month WHERE month = :month AND tenant_id = $TENANT FOR UPDATE")
            .param("month", month.atDay(1))
            .query(Int::class.java)
            .single()
        return look(person, day)
    }

    override fun look(
        person: ActorId,
        day: LocalDate,
    ): Usage {
        val tenant =
            jdbc
                .sql("SELECT used FROM usage_month WHERE month = :month AND tenant_id = $TENANT")
                .param("month", YearMonth.from(day).atDay(1))
                .query(Int::class.java)
                .optional()
                .orElse(0)
        val mine =
            jdbc
                .sql("SELECT used FROM usage_day WHERE person_id = :person AND day = :day")
                .param("person", person.value)
                .param("day", day)
                .query(Int::class.java)
                .optional()
                .orElse(0)
        return Usage(mine, tenant)
    }

    override fun count(
        person: ActorId,
        day: LocalDate,
        by: Int,
    ) {
        // The month first, as in open: the other way round two at once would wait for each other.
        add(YearMonth.from(day), by, 0)
        jdbc
            .sql(
                """
                INSERT INTO usage_day AS known (tenant_id, person_id, day, used) VALUES ($TENANT, :person, :day, :by)
                ON CONFLICT (tenant_id, person_id, day) DO UPDATE SET used = known.used + excluded.used
                """.trimIndent(),
            ).param("person", person.value)
            .param("day", day)
            .param("by", by)
            .update()
    }

    override fun spend(
        month: YearMonth,
        cost: Micros,
    ) = add(month, 0, cost.value)

    private fun add(
        month: YearMonth,
        used: Int,
        spent: Long,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO usage_month AS known (tenant_id, month, used, spent)
                VALUES ($TENANT, :month, :used, :spent)
                ON CONFLICT (tenant_id, month) DO UPDATE
                SET used = known.used + excluded.used, spent = known.spent + excluded.spent
                """.trimIndent(),
            ).param("month", month.atDay(1))
            .param("used", used)
            .param("spent", spent)
            .update()
    }

    override fun spentIn(month: YearMonth): Micros =
        transaction.executeAcrossTenants(Actor.System) {
            val sum =
                jdbc
                    .sql("SELECT coalesce(sum(spent), 0)::bigint FROM usage_month WHERE month = :month")
                    .param("month", month.atDay(1))
                    .query(Long::class.java)
                    .single()
            Micros(sum)
        }
}

@Repository
class JdbcPlans(
    private val jdbc: JdbcClient,
) : Plans {
    override fun current(): Plan? =
        jdbc
            .sql("SELECT plan FROM tenant_plan")
            .query { row, _ -> Plan.valueOf(row.getString("plan")) }
            .optional()
            .orElse(null)

    override fun record(
        plan: Plan,
        at: Instant,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO tenant_plan AS known (tenant_id, plan, decided_at) VALUES ($TENANT, :plan, :at)
                ON CONFLICT (tenant_id) DO UPDATE SET plan = excluded.plan, decided_at = excluded.decided_at
                WHERE known.decided_at <= excluded.decided_at
                """.trimIndent(),
            ).param("plan", plan.name)
            .param("at", at.sql())
            .update()
    }
}

@Repository
class JdbcConsents(
    private val jdbc: JdbcClient,
) : Consents {
    override fun agreedTo(): Int? {
        jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock_shared($LOCK)) held").query(Int::class.java).single()
        return jdbc
            .sql("SELECT version FROM health_consent WHERE version IS NOT NULL AND person_id = $PERSON")
            .query(Int::class.java)
            .optional()
            .orElse(null)
    }

    override fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    ): Boolean {
        // Waits for whoever is keeping something on the strength of the answer before.
        jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock($LOCK)) held").query(Int::class.java).single()
        return jdbc
            .sql(
                """
                INSERT INTO health_consent AS known (person_id, tenant_id, version, decided_at)
                VALUES (:person, :tenant, :version, :at)
                ON CONFLICT (person_id) DO UPDATE SET version = excluded.version, decided_at = excluded.decided_at
                WHERE known.decided_at <= excluded.decided_at
                """.trimIndent(),
            ).param("person", person.value)
            .param("tenant", TenantId.PLATFORM.value)
            .param("version", version)
            .param("at", at.sql())
            .update() == 1
    }

    private companion object {
        const val LOCK = "hashtextextended('consent:' || $PERSON, 0)"
    }
}
