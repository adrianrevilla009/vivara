package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import io.github.adrianrevilla009.vivara.dataloader.application.Quarantine
import io.github.adrianrevilla009.vivara.dataloader.application.Runs
import io.github.adrianrevilla009.vivara.dataloader.domain.Defect
import io.github.adrianrevilla009.vivara.dataloader.domain.Rejected
import io.github.adrianrevilla009.vivara.dataloader.domain.Run
import io.github.adrianrevilla009.vivara.dataloader.domain.RunId
import io.github.adrianrevilla009.vivara.dataloader.domain.RunState
import io.github.adrianrevilla009.vivara.dataloader.domain.Source
import io.github.adrianrevilla009.vivara.dataloader.domain.Tally
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@Repository
class JdbcRuns(
    private val jdbc: JdbcClient,
) : Runs {
    override fun start(run: Run): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO run (id, tenant_id, source, state, started_at, seen_at) VALUES (?, ?, ?, 'RUNNING', ?, ?)
                ON CONFLICT (source) WHERE state = 'RUNNING' DO NOTHING
                """.trimIndent(),
            ).params(run.id.value, TenantId.PLATFORM.value, run.source.name, at(run.startedAt), at(run.startedAt))
            .update() == 1

    override fun interruptSilent(
        before: Instant,
        now: Instant,
    ) {
        jdbc
            .sql("UPDATE run SET state = 'INTERRUPTED', finished_at = ? WHERE state = 'RUNNING' AND seen_at < ?")
            .params(at(now), at(before))
            .update()
    }

    override fun progress(
        id: RunId,
        more: Tally,
        now: Instant,
    ): Boolean =
        jdbc
            .sql(
                """
                UPDATE run SET read = read + ?, rejected = rejected + ?, sent = sent + ?, seen_at = ?
                WHERE id = ? AND state = 'RUNNING'
                """.trimIndent(),
            ).params(more.read, more.rejected, more.sent, at(now), id.value)
            .update() == 1

    override fun finish(
        id: RunId,
        state: RunState,
        now: Instant,
        failure: String?,
    ) {
        jdbc
            .sql(
                """
                UPDATE run SET state = :state, finished_at = :now, failure = :failure
                WHERE id = :id AND state = 'RUNNING'
                """.trimIndent(),
            ).param("state", state.name)
            .param("now", at(now))
            .param("failure", failure)
            .param("id", id.value)
            .update()
    }

    override fun find(id: RunId): Run? =
        jdbc
            .sql("SELECT * FROM run WHERE id = ?")
            .param(id.value)
            .query { row, _ -> row.toRun() }
            .optional()
            .orElse(null)

    override fun latest(limit: Int): List<Run> =
        jdbc
            .sql("SELECT * FROM run ORDER BY id DESC LIMIT ?")
            .param(limit)
            .query { row, _ -> row.toRun() }
            .list()

    private fun at(instant: Instant) = Timestamp.from(instant)

    private fun ResultSet.toRun() =
        Run(
            id = RunId(getObject("id", UUID::class.java)),
            source = Source.valueOf(getString("source")),
            state = RunState.valueOf(getString("state")),
            startedAt = getTimestamp("started_at").toInstant(),
            finishedAt = getTimestamp("finished_at")?.toInstant(),
            tally = Tally(getLong("read"), getLong("rejected"), getLong("sent")),
            failure = getString("failure"),
        )
}

@Repository
class JdbcQuarantine(
    private val jdbc: JdbcClient,
    private val batches: JdbcOperations,
) : Quarantine {
    override fun add(
        run: RunId,
        rejected: List<Rejected>,
    ) {
        batches.batchUpdate(
            "INSERT INTO rejected (run_id, position, tenant_id, source_id, defect) VALUES (?, ?, ?, ?, ?)",
            rejected.map { arrayOf<Any>(run.value, it.position, TenantId.PLATFORM.value, it.sourceId, it.defect.name) },
        )
    }

    override fun list(
        run: RunId,
        after: Long,
        limit: Int,
    ): List<Rejected> =
        jdbc
            .sql("SELECT * FROM rejected WHERE run_id = ? AND position > ? ORDER BY position LIMIT ?")
            .params(run.value, after, limit)
            .query { row, _ ->
                Rejected(row.getLong("position"), row.getString("source_id"), Defect.valueOf(row.getString("defect")))
            }.list()
}
