package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.training.application.Challenge
import io.github.adrianrevilla009.vivara.training.application.Results
import io.github.adrianrevilla009.vivara.training.application.Visibility
import io.github.adrianrevilla009.vivara.training.application.Wods
import io.github.adrianrevilla009.vivara.training.domain.ChallengeResult
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Person
import io.github.adrianrevilla009.vivara.training.domain.ResultId
import io.github.adrianrevilla009.vivara.training.domain.Score
import io.github.adrianrevilla009.vivara.training.domain.Scoring
import io.github.adrianrevilla009.vivara.training.domain.Wod
import io.github.adrianrevilla009.vivara.training.domain.WodId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDate

@Repository
class JdbcWods(
    private val jdbc: JdbcClient,
) : Wods {
    override fun between(
        from: LocalDate,
        to: LocalDate,
    ): List<Wod> =
        jdbc
            .sql("SELECT * FROM wod WHERE done_on BETWEEN :from AND :to ORDER BY done_on, id")
            .param("from", from)
            .param("to", to)
            .query { row, _ -> row.wod() }
            .list()

    override fun find(id: WodId): Wod? =
        jdbc
            .sql("SELECT * FROM wod WHERE id = :id")
            .param("id", id.value)
            .query { row, _ -> row.wod() }
            .optional()
            .orElse(null)

    override fun add(wod: Wod) {
        jdbc
            .sql(
                """
                INSERT INTO wod (id, tenant_id, done_on, title, text, scoring)
                VALUES (:id, $TENANT, :on, :title, :text, :scoring)
                """.trimIndent(),
            ).param("id", wod.id.value)
            .param("on", wod.on)
            .param("title", wod.title.value)
            .param("text", wod.text.value)
            .param("scoring", wod.scoring.name)
            .update()
    }

    override fun remove(id: WodId): Boolean =
        jdbc.sql("DELETE FROM wod WHERE id = :id").param("id", id.value).update() == 1

    private fun ResultSet.wod() =
        Wod(WodId(uuid("id")), day("done_on"), label("title"), note("text"), Scoring.valueOf(getString("scoring")))
}

/** The policies show others only results of people who chose to be seen. One's own have to be asked for by name. */
@Repository
class JdbcResults(
    private val jdbc: JdbcClient,
) : Results {
    override fun mine(challenge: Challenge): List<ChallengeResult> =
        jdbc
            .sql(
                """
                SELECT * FROM result WHERE person_id = $PERSON AND ${challenge.condition}
                ORDER BY done_on DESC, id DESC
                """.trimIndent(),
            ).param("challenge", challenge.value)
            .query { row, _ -> row.result() }
            .list()

    override fun add(
        challenge: Challenge,
        result: ChallengeResult,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO result (id, tenant_id, person_id, ${challenge.column}, done_on, value, finished, scaled, splits)
                VALUES (:id, $TENANT, :person, :challenge, :on, :value, :finished, :scaled,
                  string_to_array(:splits, ',')::int[])
                -- Of two requests at once the later one counts.
                ON CONFLICT (wod_id, person_id) DO UPDATE SET value = excluded.value, finished = excluded.finished,
                  scaled = excluded.scaled
                """.trimIndent(),
            ).param("id", result.id.value)
            .param("person", result.person.value)
            .param("challenge", challenge.value)
            .param("on", result.on)
            .param("value", result.score.value)
            .param("finished", result.score.finished)
            .param("scaled", result.score.scaled)
            .param("splits", result.splits.joinToString(","))
            .update()
    }

    override fun remove(
        challenge: Challenge,
        id: ResultId,
    ): Boolean =
        jdbc
            .sql("DELETE FROM result WHERE id = :id AND ${challenge.condition}")
            .param("id", id.value)
            .param("challenge", challenge.value)
            .update() == 1

    override fun shown(challenge: Challenge): List<Pair<Person, Score>> =
        jdbc
            .sql(
                """
                SELECT r.*, v.name FROM result r JOIN visibility v USING (tenant_id, person_id)
                WHERE ${challenge.condition} AND is_shown(r.tenant_id, r.person_id)
                """.trimIndent(),
            ).param("challenge", challenge.value)
            .query { row, _ -> Person(ActorId(row.uuid("person_id")), row.label("name")) to row.score() }
            .list()

    private val Challenge.column
        get() =
            when (this) {
                is Challenge.OfTheDay -> "wod_id"
                is Challenge.Known -> "benchmark"
            }

    private val Challenge.condition get() = "$column = :challenge"

    private val Challenge.value: Any
        get() =
            when (this) {
                is Challenge.OfTheDay -> id.value
                is Challenge.Known -> benchmark.name
            }

    private fun ResultSet.score() = Score(getLong("value"), getBoolean("finished"), getBoolean("scaled"))

    private fun ResultSet.result() =
        ChallengeResult(
            ResultId(uuid("id")),
            ActorId(uuid("person_id")),
            day("done_on"),
            score(),
            (getArray("splits").array as Array<*>).map { it as Int },
        )
}

@Repository
class JdbcVisibility(
    private val jdbc: JdbcClient,
) : Visibility {
    override fun mine(): Label? =
        jdbc
            .sql("SELECT name FROM visibility WHERE person_id = $PERSON")
            .query { row, _ -> row.label("name") }
            .optional()
            .orElse(null)

    override fun change(
        person: ActorId,
        name: Label?,
    ) {
        if (name == null) {
            jdbc.sql("DELETE FROM visibility WHERE person_id = :person").param("person", person.value).update()
        } else {
            jdbc
                .sql(
                    """
                    INSERT INTO visibility (tenant_id, person_id, name) VALUES ($TENANT, :person, :name)
                    ON CONFLICT (tenant_id, person_id) DO UPDATE SET name = excluded.name
                    """.trimIndent(),
                ).param("person", person.value)
                .param("name", name.value)
                .update()
        }
    }
}
