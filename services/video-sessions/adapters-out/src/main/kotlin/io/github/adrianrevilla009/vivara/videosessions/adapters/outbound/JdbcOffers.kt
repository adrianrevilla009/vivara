package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.videosessions.application.Members
import io.github.adrianrevilla009.vivara.videosessions.application.Offers
import io.github.adrianrevilla009.vivara.videosessions.domain.Offer
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

@Repository
class JdbcOffers(
    private val jdbc: JdbcClient,
) : Offers {
    override fun all(): List<Offer> =
        jdbc.sql("SELECT * FROM offer ORDER BY name, professional").query { row, _ -> row.offer() }.list()

    override fun of(professional: ActorId): Offer? =
        jdbc
            .sql("SELECT * FROM offer WHERE professional = :professional")
            .param("professional", professional.value)
            .query { row, _ -> row.offer() }
            .optional()
            .orElse(null)

    override fun save(offer: Offer) {
        jdbc
            .sql(
                """
                INSERT INTO offer (tenant_id, professional, name, title, minutes, pause, time_zone, hours, questions)
                VALUES ($TENANT, :professional, :name, :title, :minutes, :pause, :zone, :hours::jsonb,
                  :questions::jsonb)
                ON CONFLICT (tenant_id, professional) DO UPDATE SET name = excluded.name, title = excluded.title,
                  minutes = excluded.minutes, pause = excluded.pause, time_zone = excluded.time_zone,
                  hours = excluded.hours, questions = excluded.questions
                """.trimIndent(),
            ).param("professional", offer.professional.id.value)
            .param("name", offer.professional.name.value)
            .param("title", offer.title.value)
            .param("minutes", offer.length.toMinutes())
            .param("pause", offer.pause.toMinutes())
            .param("zone", offer.zone.id)
            .param("hours", offer.hours.toStored())
            .param("questions", offer.questions.toJson())
            .update()
    }

    override fun remove(professional: ActorId) {
        jdbc
            .sql("DELETE FROM offer WHERE professional = :professional")
            .param("professional", professional.value)
            .update()
    }

    private fun ResultSet.offer() =
        Offer(
            person("professional", "name"),
            label("title"),
            Duration.ofMinutes(getLong("minutes")),
            Duration.ofMinutes(getLong("pause")),
            ZoneId.of(getString("time_zone")),
            hours(),
            questions(),
        )
}

@Repository
class JdbcMembers(
    private val jdbc: JdbcClient,
) : Members {
    /** In one order, so that two who lock each other never wait for ever. */
    override fun lock(
        tenant: TenantId,
        people: Collection<ActorId>,
    ) = people.map { "person:$tenant:$it" }.sorted().forEach { jdbc.lock(it) }

    override fun note(
        person: ActorId,
        here: Boolean,
        offering: Boolean,
        at: Instant,
    ): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO member AS known (tenant_id, person_id, here, offering, noted_at)
                VALUES ($TENANT, :person, :here, :offering, :at)
                ON CONFLICT (tenant_id, person_id) DO UPDATE SET here = excluded.here, offering = excluded.offering,
                  noted_at = excluded.noted_at
                WHERE known.noted_at <= excluded.noted_at
                """.trimIndent(),
            ).param("person", person.value)
            .param("here", here)
            .param("offering", offering)
            .param("at", at.sql())
            .update() == 1

    override fun hasLeft(person: ActorId): Boolean = known("NOT here", person)

    override fun offersNoMore(person: ActorId): Boolean = known("NOT (here AND offering)", person)

    private fun known(
        what: String,
        person: ActorId,
    ): Boolean =
        jdbc
            .sql("SELECT $what FROM member WHERE person_id = :person")
            .param("person", person.value)
            .query(Boolean::class.java)
            .optional()
            .orElse(false)
}
