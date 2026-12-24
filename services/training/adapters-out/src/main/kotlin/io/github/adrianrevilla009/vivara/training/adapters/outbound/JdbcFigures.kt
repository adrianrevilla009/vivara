package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.training.application.Consents
import io.github.adrianrevilla009.vivara.training.application.Figures
import io.github.adrianrevilla009.vivara.training.application.Members
import io.github.adrianrevilla009.vivara.training.domain.Figure
import io.github.adrianrevilla009.vivara.training.domain.FigureKind
import io.github.adrianrevilla009.vivara.training.domain.Source
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.LocalDate

/** The policies of the table show a person their own rows only. */
@Repository
class JdbcFigures(
    private val jdbc: JdbcClient,
) : Figures {
    override fun between(
        kind: FigureKind,
        from: LocalDate,
        to: LocalDate,
    ): List<Figure> =
        jdbc
            .sql("SELECT * FROM figure WHERE kind = :kind AND noted_on BETWEEN :from AND :to ORDER BY noted_on")
            .param("kind", kind.name)
            .param("from", from)
            .param("to", to)
            .query { row, _ ->
                Figure(row.day("noted_on"), kind, row.getBigDecimal("value"), Source.valueOf(row.getString("source")))
            }.list()

    override fun note(
        person: ActorId,
        figure: Figure,
    ) {
        insert(person, figure, "DO UPDATE SET value = excluded.value, source = excluded.source")
    }

    override fun remove(
        kind: FigureKind,
        on: LocalDate,
    ): Boolean =
        jdbc
            .sql("DELETE FROM figure WHERE kind = :kind AND noted_on = :on")
            .param("kind", kind.name)
            .param("on", on)
            .update() == 1

    override fun merge(
        person: ActorId,
        figures: List<Figure>,
    ): Int =
        figures.sumOf {
            insert(
                person,
                it,
                """
                DO UPDATE SET value = excluded.value, source = excluded.source
                WHERE known.source <> 'MANUAL' AND known.value <> excluded.value
                """.trimIndent(),
            )
        }

    private fun insert(
        person: ActorId,
        figure: Figure,
        otherwise: String,
    ): Int =
        jdbc
            .sql(
                """
                INSERT INTO figure AS known (tenant_id, person_id, kind, noted_on, value, source)
                VALUES ($TENANT, :person, :kind, :on, :value, :source)
                ON CONFLICT (tenant_id, person_id, kind, noted_on) $otherwise
                """.trimIndent(),
            ).param("person", person.value)
            .param("kind", figure.kind.name)
            .param("on", figure.on)
            .param("value", figure.value)
            .param("source", figure.source.name)
            .update()
}

@Repository
class JdbcConsents(
    private val jdbc: JdbcClient,
) : Consents {
    override fun agreedTo(person: ActorId): Int? {
        // Whoever takes the consent back waits until what is being written is there.
        jdbc.lock("consent:$person", shared = true)
        return jdbc
            .sql("SELECT version FROM health_consent WHERE person_id = :person AND version IS NOT NULL")
            .param("person", person.value)
            .query(Int::class.java)
            .optional()
            .orElse(null)
    }

    override fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    ): Boolean {
        jdbc.lock("consent:$person")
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
}

@Repository
class JdbcMembers(
    private val jdbc: JdbcClient,
) : Members {
    override fun note(
        person: ActorId,
        here: Boolean,
        at: Instant,
    ): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO member AS known (tenant_id, person_id, here, noted_at) VALUES ($TENANT, :person, :here, :at)
                ON CONFLICT (tenant_id, person_id) DO UPDATE SET here = excluded.here, noted_at = excluded.noted_at
                WHERE known.noted_at <= excluded.noted_at
                """.trimIndent(),
            ).param("person", person.value)
            .param("here", here)
            .param("at", at.sql())
            .update() == 1

    override fun hasLeft(person: ActorId): Boolean =
        jdbc
            .sql("SELECT NOT here FROM member WHERE person_id = :person")
            .param("person", person.value)
            .query(Boolean::class.java)
            .optional()
            .orElse(false)
}
