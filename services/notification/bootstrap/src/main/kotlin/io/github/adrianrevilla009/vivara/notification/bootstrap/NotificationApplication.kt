package io.github.adrianrevilla009.vivara.notification.bootstrap

import io.github.adrianrevilla009.vivara.notification.adapters.inbound.AppointmentListener
import io.github.adrianrevilla009.vivara.notification.adapters.inbound.BookingListener
import io.github.adrianrevilla009.vivara.notification.adapters.inbound.ConversationListener
import io.github.adrianrevilla009.vivara.notification.adapters.inbound.MembershipListener
import io.github.adrianrevilla009.vivara.notification.adapters.inbound.PushSettings
import io.github.adrianrevilla009.vivara.notification.adapters.outbound.PushProperties
import io.github.adrianrevilla009.vivara.notification.application.Attempts
import io.github.adrianrevilla009.vivara.notification.application.Contacts
import io.github.adrianrevilla009.vivara.notification.application.Desk
import io.github.adrianrevilla009.vivara.notification.application.KeepContacts
import io.github.adrianrevilla009.vivara.notification.application.Mail
import io.github.adrianrevilla009.vivara.notification.application.Members
import io.github.adrianrevilla009.vivara.notification.application.Messages
import io.github.adrianrevilla009.vivara.notification.application.OperateMessages
import io.github.adrianrevilla009.vivara.notification.application.PlanMessages
import io.github.adrianrevilla009.vivara.notification.application.Push
import io.github.adrianrevilla009.vivara.notification.application.Queue
import io.github.adrianrevilla009.vivara.notification.application.SendMessages
import io.github.adrianrevilla009.vivara.notification.application.Subscriptions
import io.github.adrianrevilla009.vivara.notification.application.Tally
import io.github.adrianrevilla009.vivara.notification.application.Trail
import io.github.adrianrevilla009.vivara.notification.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.notification"])
class NotificationApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<NotificationApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
@Suppress("LongParameterList") // the ports of each use case
class UseCases {
    @Bean
    fun pushSettings(properties: PushProperties) = PushSettings(properties.publicKey, properties.hosts)

    @Bean
    fun desk(
        contacts: Contacts,
        subscriptions: Subscriptions,
        attempts: Attempts,
    ) = Desk(contacts, subscriptions, attempts)

    @Bean
    fun keepContacts(
        work: Work,
        desk: Desk,
        members: Members,
        messages: Messages,
    ) = KeepContacts(work, desk.contacts, members, desk.subscriptions, messages, TimeSource.system())

    @Bean
    fun planMessages(
        work: Work,
        contacts: Contacts,
        messages: Messages,
    ) = PlanMessages(work, contacts, messages, TimeSource.system())

    @Bean
    fun sendMessages(
        work: Work,
        queue: Queue,
        desk: Desk,
        mail: Mail,
        push: Push,
        tally: Tally,
    ) = SendMessages(work, queue, desk, mail, push, tally, TimeSource.system())

    @Bean
    fun operateMessages(
        work: Work,
        queue: Queue,
        attempts: Attempts,
        trail: Trail,
    ) = OperateMessages(work, queue, attempts, trail, TimeSource.system())
}

/** What this service listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun bookings() = topic(BookingListener.TOPIC)

    @Bean
    fun bookingDeadLetters() = topic("${BookingListener.TOPIC}-dlt")

    @Bean
    fun conversations() = topic(ConversationListener.TOPIC)

    @Bean
    fun conversationDeadLetters() = topic("${ConversationListener.TOPIC}-dlt")

    @Bean
    fun appointments() = topic(AppointmentListener.TOPIC)

    @Bean
    fun appointmentDeadLetters() = topic("${AppointmentListener.TOPIC}-dlt")

    @Bean
    fun members() = topic(MembershipListener.TOPIC)

    @Bean
    fun memberDeadLetters() = topic("${MembershipListener.TOPIC}-dlt")

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}
