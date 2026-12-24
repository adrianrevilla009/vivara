package io.github.adrianrevilla009.vivara.notification.application

import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.News
import io.github.adrianrevilla009.vivara.notification.domain.Preferences
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource

/** Turns what happens to bookings and appointments into messages. */
class PlanMessages(
    private val work: Work,
    private val contacts: Contacts,
    private val messages: Messages,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Repeated and outdated news change nothing. */
    fun hear(news: News) {
        // The two people of an appointment are in one tenant.
        work.run(news.readers.first().tenant) {
            if (messages.isNews(news.booking, news.revision, until = news.about.startsAt)) {
                // Whatever was planned is about something that has changed.
                messages.cancel(news.booking)
                news.readers.forEach { plan(news, it) }
            }
        }
    }

    /** On every channel; whether the person wants it is asked when the message leaves. */
    private fun plan(
        news: News,
        reader: Reader,
    ) {
        val preferences = contacts.find(reader)?.preferences ?: Preferences()
        for ((kind, due) in news.calls(reader, preferences.remindBefore, time.now())) {
            for (channel in Channel.entries) {
                messages.add(Message(MessageId(ids.next()), reader, news.booking, kind, channel, news.about, due))
            }
        }
    }
}
