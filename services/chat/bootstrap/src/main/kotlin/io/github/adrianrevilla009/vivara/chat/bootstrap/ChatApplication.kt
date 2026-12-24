package io.github.adrianrevilla009.vivara.chat.bootstrap

import com.mongodb.MongoException
import com.mongodb.MongoSocketException
import com.mongodb.MongoTimeoutException
import io.github.adrianrevilla009.vivara.chat.adapters.inbound.MembershipListener
import io.github.adrianrevilla009.vivara.chat.application.ChatEvents
import io.github.adrianrevilla009.vivara.chat.application.Conversations
import io.github.adrianrevilla009.vivara.chat.application.Converse
import io.github.adrianrevilla009.vivara.chat.application.KeepGroups
import io.github.adrianrevilla009.vivara.chat.application.KnowPeople
import io.github.adrianrevilla009.vivara.chat.application.Listen
import io.github.adrianrevilla009.vivara.chat.application.Messages
import io.github.adrianrevilla009.vivara.chat.application.Moderate
import io.github.adrianrevilla009.vivara.chat.application.ModerationLog
import io.github.adrianrevilla009.vivara.chat.application.People
import io.github.adrianrevilla009.vivara.chat.application.Reports
import io.github.adrianrevilla009.vivara.chat.application.Rounds
import io.github.adrianrevilla009.vivara.chat.application.TellWhoWaits
import io.github.adrianrevilla009.vivara.chat.application.Work
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.spring.ExceptionTranslator
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder
import java.time.Clock
import java.time.Duration

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.chat"])
class ChatApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<ChatApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
@Suppress("LongParameterList") // the ports of each use case
class UseCases {
    /** MongoDB keeps milliseconds, so nobody gets more than what is read back later. */
    @Bean
    fun time(): TimeSource = TimeSource.of(Clock.tick(Clock.systemUTC(), Duration.ofMillis(1)))

    @Bean
    fun listen() = Listen()

    @Bean
    fun knowPeople(
        work: Work,
        people: People,
        conversations: Conversations,
        time: TimeSource,
    ) = KnowPeople(work, people, conversations, time)

    @Bean
    fun keepGroups(
        work: Work,
        people: People,
        conversations: Conversations,
        time: TimeSource,
    ) = KeepGroups(work, people, conversations, time)

    @Bean
    fun converse(
        work: Work,
        people: People,
        conversations: Conversations,
        messages: Messages,
        time: TimeSource,
    ) = Converse(work, people, conversations, messages, time)

    @Bean
    fun moderate(
        work: Work,
        people: People,
        conversations: Conversations,
        messages: Messages,
        reports: Reports,
        log: ModerationLog,
        time: TimeSource,
    ) = Moderate(work, people, conversations, messages, reports, log, time)

    @Bean
    fun tellWhoWaits(
        work: Work,
        rounds: Rounds,
        conversations: Conversations,
        messages: Messages,
        events: ChatEvents,
        time: TimeSource,
    ) = TellWhoWaits(work, rounds, conversations, messages, events, time)

    /** The database is changing its primary, or too many wanted to change the same. */
    private val Throwable.isPassing
        get() = this is MongoException && hasErrorLabel(MongoException.TRANSIENT_TRANSACTION_ERROR_LABEL)

    /** Without the database the answer is "try again", not "something is wrong". */
    @Bean
    fun databaseAway() =
        ExceptionTranslator {
            if (it is MongoTimeoutException || it is MongoSocketException || it.isPassing) {
                PlatformException(PlatformErrors.UNAVAILABLE, "Try again in a moment.", cause = it)
            } else {
                null
            }
        }
}

/** What this service writes and listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun conversationTopic() = topic("vivara.chat.conversation.v1")

    @Bean
    fun memberships() = topic(MembershipListener.TOPIC)

    @Bean
    fun membershipsDeadLetters() = topic("${MembershipListener.TOPIC}-dlt")

    private fun topic(name: String): NewTopic =
        TopicBuilder
            .name(name)
            .partitions(PARTITIONS)
            .build()

    private companion object {
        const val PARTITIONS = 3
    }
}
