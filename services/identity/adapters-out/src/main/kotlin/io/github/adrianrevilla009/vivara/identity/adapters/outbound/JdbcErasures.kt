package io.github.adrianrevilla009.vivara.identity.adapters.outbound

import io.github.adrianrevilla009.vivara.identity.application.ErasureRequests
import io.github.adrianrevilla009.vivara.identity.application.Erasures
import io.github.adrianrevilla009.vivara.identity.domain.Erasure
import io.github.adrianrevilla009.vivara.identity.domain.ErasureId
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.platform.privacy.ErasureRequest
import io.github.adrianrevilla009.vivara.platform.privacy.PrivacyMessages
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.util.UUID

@Repository
class JdbcErasures(
    private val jdbc: JdbcClient,
) : Erasures {
    override fun of(person: ActorId): Erasure? =
        jdbc
            .sql("SELECT * FROM erasure WHERE person_id = ? FOR UPDATE")
            .param(person.value)
            .query { row, _ -> row.toErasure() }
            .optional()
            .orElse(null)

    override fun add(erasure: Erasure) {
        val sql =
            "INSERT INTO erasure (id, tenant_id, person_id, requested_at, round, asked_at) VALUES (?, ?, ?, ?, ?, ?)"
        jdbc
            .sql(sql)
            .params(
                erasure.id.value,
                TenantId.PLATFORM.value,
                erasure.person.value,
                Timestamp.from(erasure.requestedAt),
                erasure.round,
                Timestamp.from(erasure.askedAt),
            ).update()
    }

    override fun save(erasure: Erasure) {
        jdbc
            .sql("UPDATE erasure SET round = ?, asked_at = ?, answered = ?, finished_at = ? WHERE id = ?")
            .params(
                listOf(
                    erasure.round,
                    Timestamp.from(erasure.askedAt),
                    erasure.answered.sorted().toTypedArray(),
                    erasure.finishedAt?.let(Timestamp::from),
                    erasure.id.value,
                ),
            ).update()
    }
}

internal fun ResultSet.toErasure() =
    Erasure(
        id = ErasureId(getObject("id", UUID::class.java)),
        person = ActorId(getObject("person_id", UUID::class.java)),
        requestedAt = getTimestamp("requested_at").toInstant(),
        round = getInt("round"),
        askedAt = getTimestamp("asked_at").toInstant(),
        answered = (getArray("answered").array as Array<*>).map { "$it" }.toSet(),
        finishedAt = getTimestamp("finished_at")?.toInstant(),
    )

/** Publishes to `vivara.privacy.erasure.v1`, keyed by person. */
@Component
class OutboxErasureRequests(
    private val outbox: Outbox,
) : ErasureRequests {
    override fun ask(erasure: Erasure) {
        val request = ErasureRequest(erasure.id.value, erasure.person, erasure.round)
        val message = PrivacyMessages.request(UuidV7.generate(), request, erasure.askedAt)
        outbox.append(
            OutboxEvent(message.id, TenantId.PLATFORM, message.stream, message.key, message.type, message.payload),
        )
    }
}
