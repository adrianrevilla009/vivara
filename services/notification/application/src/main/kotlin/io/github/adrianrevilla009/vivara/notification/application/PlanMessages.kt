package io.github.adrianrevilla009.vivara.notification.application

import io.github.adrianrevilla009.vivara.notification.domain.BookingNews
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.Kind
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.Preferences
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Instant

/** Turns what happens to bookings into messages. */
class PlanMessages(
    private val work: Work,
    private val contacts: Contacts,
    private val messages: Messages,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Repeated and outdated news change nothing. */
    fun hear(news: BookingNews) {
        work.run(news.reader.tenant) {
            if (messages.isNews(news.booking, news.revision, until = news.about.startsAt)) {
                // Whatever was planned is about a booking that has changed.
                messages.cancel(news.booking)
                val preferences = contacts.find(news.reader)?.preferences ?: Preferences()
                news.calls(preferences.remindBefore, time.now()).forEach { (kind, due) -> plan(news, kind, due) }
            }
        }
    }

    /** On every channel; whether the person wants it is asked when the message leaves. */
    private fun plan(
        news: BookingNews,
        kind: Kind,
        due: Instant,
    ) = Channel.entries.forEach { channel ->
        val id = MessageId(ids.next())
        messages.add(Message(id, news.reader, news.booking, kind, channel, news.about, due))
    }
}
