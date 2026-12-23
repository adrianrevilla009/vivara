package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.Analyses
import io.github.adrianrevilla009.vivara.photoanalysis.application.Jobs
import io.github.adrianrevilla009.vivara.photoanalysis.application.Photo
import io.github.adrianrevilla009.vivara.photoanalysis.application.Waiting
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Analysis
import io.github.adrianrevilla009.vivara.photoanalysis.domain.AnalysisId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Failure
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Language
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Sentence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.State
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Verdict
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.module.kotlin.readValue
import java.sql.ResultSet
import java.time.Instant

@Repository
class JdbcAnalyses(
    private val jdbc: JdbcClient,
) : Analyses {
    override fun find(id: AnalysisId): Analysis? =
        jdbc
            .sql("SELECT * FROM analysis WHERE id = :id")
            .param("id", id.value)
            .query { row, _ -> row.analysis() }
            .optional()
            .orElse(null)

    override fun answered(fingerprint: String): Analysis? =
        jdbc
            .sql(
                """
                SELECT * FROM analysis WHERE fingerprint = :fingerprint AND state = 'READ'
                ORDER BY read_at DESC LIMIT 1
                """.trimIndent(),
            ).param("fingerprint", fingerprint)
            .query { row, _ -> row.analysis() }
            .optional()
            .orElse(null)

    override fun add(analysis: Analysis) {
        jdbc
            .sql(
                """
                INSERT INTO analysis (id, tenant_id, person_id, kind, language, sentence, after_id, fingerprint,
                  asked_at, state, why, read_at, reading, verdict)
                VALUES (:id, $TENANT, :person, :kind, :language, :sentence, :after, :fingerprint,
                  :asked, :state, :why, :read, :reading::jsonb, :verdict::jsonb)
                """.trimIndent(),
            ).params(analysis.state.columns())
            .param("id", analysis.id.value)
            .param("person", analysis.person.value)
            .param("kind", analysis.kind.name)
            .param("language", analysis.language.code)
            .param("sentence", analysis.sentence?.value)
            .param("after", analysis.after?.value)
            .param("fingerprint", analysis.fingerprint)
            .param("asked", analysis.askedAt.sql())
            .param("verdict", analysis.verdict?.let { JSON.writeValueAsString(it.toStored()) })
            .update()
    }

    /** What was asked never changes. */
    override fun save(analysis: Analysis) {
        jdbc
            .sql(
                """
                UPDATE analysis SET state = :state, why = :why, read_at = :read, reading = :reading::jsonb
                WHERE id = :id
                """.trimIndent(),
            ).params(analysis.state.columns())
            .param("id", analysis.id.value)
            .update()
    }

    override fun judge(
        id: AnalysisId,
        verdict: Verdict,
    ): Boolean =
        jdbc
            .sql("UPDATE analysis SET verdict = :verdict::jsonb WHERE id = :id AND verdict IS NULL")
            .param("id", id.value)
            .param("verdict", JSON.writeValueAsString(verdict.toStored()))
            .update() == 1

    override fun remove(id: AnalysisId) {
        jdbc.sql("DELETE FROM analysis WHERE id = :id").param("id", id.value).update()
    }

    /** The policy `farewell` says whose. A condition here would need the right to read them. */
    override fun removeAll(until: Instant?) {
        jdbc
            .sql("SELECT set_config('app.remove_until', :until, true)")
            .param("until", until?.toString() ?: "infinity")
            .query(String::class.java)
            .single()
        jdbc.sql("DELETE FROM analysis").update()
    }

    private fun State.columns(): Map<String, Any?> {
        val none = mapOf("state" to "WAITING", "why" to null, "read" to null, "reading" to null)
        return when (this) {
            is State.Waiting -> {
                none
            }

            is State.Failed -> {
                none + mapOf("state" to "FAILED", "why" to why.name, "read" to at.sql())
            }

            is State.Read -> {
                val json = JSON.writeValueAsString(reading.toStored())
                none + mapOf("state" to "READ", "read" to at.sql(), "reading" to json)
            }
        }
    }

    private fun ResultSet.analysis() =
        Analysis(
            id = AnalysisId(uuid("id")),
            person = ActorId(uuid("person_id")),
            kind = Kind.valueOf(getString("kind")),
            language = checkNotNull(Language.of(getString("language"))),
            sentence = getString("sentence")?.let(Sentence::of),
            after = uuidOrNull("after_id")?.let(::AnalysisId),
            fingerprint = getString("fingerprint"),
            askedAt = instant("asked_at"),
            state =
                when (getString("state")) {
                    "READ" -> {
                        State.Read(
                            JSON.readValue<StoredReading>(getString("reading")).toReading(),
                            instant("read_at"),
                        )
                    }

                    "FAILED" -> {
                        State.Failed(Failure.valueOf(getString("why")), instant("read_at"))
                    }

                    else -> {
                        State.Waiting
                    }
                },
            verdict = getString("verdict")?.let { JSON.readValue<StoredVerdict>(it).toVerdict() },
        )
}

@Repository
class JdbcJobs(
    private val jdbc: JdbcClient,
    private val transaction: TenantTransaction,
) : Jobs {
    override fun due(
        now: Instant,
        limit: Int,
    ): List<Waiting> =
        transaction.executeAcrossTenants(Actor.System) {
            jdbc
                .sql("SELECT * FROM job WHERE next_at <= :now ORDER BY next_at LIMIT :limit")
                .param("now", now.sql())
                .param("limit", limit)
                .query { row, _ ->
                    Waiting(
                        TenantId(row.uuid("tenant_id")),
                        ActorId(row.uuid("person_id")),
                        AnalysisId(row.uuid("analysis_id")),
                    )
                }.list()
        }

    override fun add(
        id: AnalysisId,
        photo: Photo?,
        at: Instant,
    ) {
        jdbc
            .sql("INSERT INTO job (analysis_id, tenant_id, person_id, next_at) VALUES (:id, $TENANT, $PERSON, :at)")
            .param("id", id.value)
            .param("at", at.sql())
            .update()
        photo?.let {
            jdbc
                .sql(
                    "INSERT INTO photo (analysis_id, tenant_id, person_id, jpeg) VALUES (:id, $TENANT, $PERSON, :jpeg)",
                ).param("id", id.value)
                .param("jpeg", it.jpeg)
                .update()
        }
    }

    override fun claim(
        id: AnalysisId,
        now: Instant,
        until: Instant,
    ): Int? =
        jdbc
            .sql(
                """
                UPDATE job SET next_at = :until, attempts = attempts + 1
                WHERE analysis_id = :id AND next_at <= :now RETURNING attempts
                """.trimIndent(),
            ).param("id", id.value)
            .param("now", now.sql())
            .param("until", until.sql())
            .query(Int::class.java)
            .optional()
            .orElse(null)

    override fun photoOf(id: AnalysisId): Photo? =
        jdbc
            .sql("SELECT jpeg FROM photo WHERE analysis_id = :id")
            .param("id", id.value)
            .query { row, _ -> Photo(row.getBytes("jpeg")) }
            .optional()
            .orElse(null)

    override fun postpone(
        id: AnalysisId,
        until: Instant,
    ) {
        jdbc
            .sql("UPDATE job SET next_at = :until WHERE analysis_id = :id")
            .param("id", id.value)
            .param("until", until.sql())
            .update()
    }

    override fun remove(id: AnalysisId) {
        jdbc.sql("DELETE FROM job WHERE analysis_id = :id").param("id", id.value).update()
    }

    /** The policy `old` says which. */
    override fun forgetOld(): Int =
        transaction.executeAcrossTenants(Actor.System) { jdbc.sql("DELETE FROM analysis").update() }
}
