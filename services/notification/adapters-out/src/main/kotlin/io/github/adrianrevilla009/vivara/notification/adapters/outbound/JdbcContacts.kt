package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.notification.application.Contacts
import io.github.adrianrevilla009.vivara.notification.application.Members
import io.github.adrianrevilla009.vivara.notification.application.Subscriptions
import io.github.adrianrevilla009.vivara.notification.domain.Contact
import io.github.adrianrevilla009.vivara.notification.domain.EmailAddress
import io.github.adrianrevilla009.vivara.notification.domain.Language
import io.github.adrianrevilla009.vivara.notification.domain.Preferences
import io.github.adrianrevilla009.vivara.notification.domain.QuietHours
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.notification.domain.Subscription
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Base64
import java.util.UUID

@Repository
class JdbcContacts(
    private val jdbc: JdbcClient,
) : Contacts {
    override fun find(reader: Reader): Contact? = one(reader, "")

    override fun findToChange(reader: Reader): Contact? = one(reader, "FOR UPDATE")

    private fun one(
        reader: Reader,
        lock: String,
    ): Contact? =
        jdbc
            .sql("SELECT * FROM contact WHERE person_id = :person $lock")
            .param("person", reader.person.value)
            .query { row, _ -> row.toContact() }
            .optional()
            .orElse(null)

    private fun ResultSet.toContact(): Contact {
        val from = getObject("quiet_from", LocalTime::class.java)
        val to = getObject("quiet_to", LocalTime::class.java)
        return Contact(
            email = getString("email")?.let(::EmailAddress),
            language = Language.valueOf(getString("language")),
            zone = ZoneId.of(getString("time_zone")),
            preferences =
                Preferences(
                    getBoolean("wants_email"),
                    getBoolean("wants_push"),
                    if (from != null && to != null) QuietHours(from, to) else null,
                    Duration.ofMinutes(getLong("remind_minutes")),
                ),
        )
    }

    override fun save(
        reader: Reader,
        contact: Contact,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO contact (tenant_id, person_id, email, language, time_zone, wants_email, wants_push,
                  quiet_from, quiet_to, remind_minutes)
                VALUES ($TENANT, :person, :email, :language, :zone, :wantsEmail, :wantsPush, :from, :to, :remind)
                ON CONFLICT (tenant_id, person_id) DO UPDATE
                SET email = excluded.email, language = excluded.language, time_zone = excluded.time_zone,
                  wants_email = excluded.wants_email, wants_push = excluded.wants_push,
                  quiet_from = excluded.quiet_from, quiet_to = excluded.quiet_to,
                  remind_minutes = excluded.remind_minutes
                """.trimIndent(),
            ).param("person", reader.person.value)
            .param("email", contact.email?.value)
            .param("language", contact.language.name)
            .param("zone", contact.zone.id)
            .param("wantsEmail", contact.preferences.email)
            .param("wantsPush", contact.preferences.push)
            .param("from", contact.preferences.quiet?.from)
            .param("to", contact.preferences.quiet?.to)
            .param("remind", contact.preferences.remindBefore.toMinutes())
            .update()
    }

    override fun forget(reader: Reader) {
        jdbc.sql("DELETE FROM contact WHERE person_id = :person").param("person", reader.person.value).update()
    }
}

@Repository
class JdbcMembers(
    private val jdbc: JdbcClient,
) : Members {
    override fun note(
        reader: Reader,
        here: Boolean,
        at: Instant,
    ): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO member (tenant_id, person_id, here, noted_at) VALUES ($TENANT, :person, :here, :at)
                ON CONFLICT (tenant_id, person_id) DO UPDATE SET here = excluded.here, noted_at = excluded.noted_at
                WHERE excluded.noted_at >= member.noted_at
                """.trimIndent(),
            ).param("person", reader.person.value)
            .param("here", here)
            .param("at", at.sql())
            .update() == 1

    override fun hasLeft(reader: Reader): Boolean =
        jdbc
            .sql("SELECT EXISTS (SELECT FROM member WHERE person_id = :person AND NOT here)")
            .param("person", reader.person.value)
            .query(Boolean::class.java)
            .single()
}

@Repository
class JdbcSubscriptions(
    private val jdbc: JdbcClient,
    private val push: PushProperties,
) : Subscriptions {
    override fun of(reader: Reader): List<Subscription> =
        jdbc
            .sql("SELECT endpoint, key, secret FROM subscription WHERE person_id = :person ORDER BY id")
            .param("person", reader.person.value)
            .query { row, _ -> listOfNotNull(row.toSubscription()) }
            .list()
            .flatten()

    /** Checked again: the known push services may have changed since it was stored. */
    private fun ResultSet.toSubscription(): Subscription? {
        val text = Base64.getUrlEncoder()
        return Subscription.of(
            getString("endpoint"),
            text.encodeToString(getBytes("key")),
            text.encodeToString(getBytes("secret")),
            push.hosts,
        )
    }

    override fun save(
        reader: Reader,
        subscription: Subscription,
    ) {
        jdbc
            .sql("DELETE FROM subscription WHERE id = :id AND person_id <> :person")
            .param("id", subscription.id)
            .param("person", reader.person.value)
            .update()
        jdbc
            .sql(
                """
                INSERT INTO subscription (id, tenant_id, person_id, endpoint, key, secret)
                VALUES (:id, $TENANT, :person, :endpoint, :key, :secret)
                ON CONFLICT (tenant_id, person_id, id) DO UPDATE SET key = excluded.key, secret = excluded.secret
                """.trimIndent(),
            ).param("id", subscription.id)
            .param("person", reader.person.value)
            .param("endpoint", "${subscription.endpoint}")
            .param("key", subscription.key)
            .param("secret", subscription.secret)
            .update()
    }

    override fun remove(
        reader: Reader,
        id: UUID,
    ) {
        jdbc
            .sql("DELETE FROM subscription WHERE person_id = :person AND id = :id")
            .param("person", reader.person.value)
            .param("id", id)
            .update()
    }
}
