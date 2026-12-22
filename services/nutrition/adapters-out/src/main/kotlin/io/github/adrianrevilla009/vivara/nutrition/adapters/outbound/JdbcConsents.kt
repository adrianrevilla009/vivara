package io.github.adrianrevilla009.vivara.nutrition.adapters.outbound

import io.github.adrianrevilla009.vivara.nutrition.application.Consents
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

@Repository
class JdbcConsents(
    private val jdbc: JdbcClient,
) : Consents {
    override fun agreedTo(): Int? =
        jdbc
            .sql(
                "SELECT version FROM health_consent " +
                    "WHERE version IS NOT NULL AND person_id = current_setting('app.person_id')::uuid",
            ).query(Int::class.java)
            .optional()
            .orElse(null)

    override fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    ) {
        jdbc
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
            .param("at", Timestamp.from(at))
            .update()
    }
}
