package io.github.adrianrevilla009.vivara.notification.application

import io.github.adrianrevilla009.vivara.notification.domain.Contact
import io.github.adrianrevilla009.vivara.notification.domain.EmailAddress
import io.github.adrianrevilla009.vivara.notification.domain.Language
import io.github.adrianrevilla009.vivara.notification.domain.Preferences
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.notification.domain.Subscription
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.ZoneId
import java.util.UUID

/** Why a request was refused; expected outcomes, not errors. */
enum class Refusal {
    NOT_FOUND,

    /** The person has not been introduced in this tenant yet. */
    UNKNOWN_PERSON,
    TOO_MANY,
}

/** What people decide about their messages. */
class KeepContacts(
    private val work: Work,
    private val contacts: Contacts,
    private val subscriptions: Subscriptions,
    private val messages: Messages,
    private val time: TimeSource,
) {
    /** The person's own sign-in tells how to reach them. Their preferences stay. */
    fun introduce(
        reader: Reader,
        email: EmailAddress?,
        language: Language,
        zone: ZoneId,
    ) {
        work.run(reader.tenant) {
            val known = contacts.find(reader)
            val contact =
                known?.copy(email = email, language = language, zone = zone) ?: Contact(email, language, zone)
            if (contact != known) contacts.save(reader, contact)
        }
    }

    fun preferences(reader: Reader): Preferences =
        work.run(reader.tenant) { contacts.find(reader)?.preferences ?: Preferences() }

    fun prefer(
        reader: Reader,
        preferences: Preferences,
    ): Outcome<Refusal, Unit> =
        withContact(reader) {
            contacts.save(reader, it.copy(preferences = preferences))
            messages.moveReminders(reader, preferences.remindBefore, time.now())
            Outcome.success(Unit)
        }

    fun subscribe(
        reader: Reader,
        subscription: Subscription,
    ): Outcome<Refusal, UUID> =
        withContact(reader) {
            val others = subscriptions.of(reader).count { it.id != subscription.id }
            if (others >= MOST_BROWSERS) {
                Outcome.failure(Refusal.TOO_MANY)
            } else {
                subscriptions.save(reader, subscription)
                Outcome.success(subscription.id)
            }
        }

    fun unsubscribe(
        reader: Reader,
        id: UUID,
    ) {
        work.run(reader.tenant) { subscriptions.remove(reader, id) }
    }

    /** Somebody left the tenant. If they come back, their next sign-in introduces them again. */
    fun forget(reader: Reader) {
        work.run(reader.tenant) {
            messages.cancelAll(reader)
            contacts.forget(reader)
        }
    }

    private fun <T : Any> withContact(
        reader: Reader,
        change: (Contact) -> Outcome<Refusal, T>,
    ): Outcome<Refusal, T> =
        work.run(reader.tenant) { contacts.find(reader)?.let(change) ?: Outcome.failure(Refusal.UNKNOWN_PERSON) }

    companion object {
        const val MOST_BROWSERS = 10
    }
}
