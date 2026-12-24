package io.github.adrianrevilla009.vivara.videosessions.bootstrap

import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.videosessions.adapters.inbound.ConsentListener
import io.github.adrianrevilla009.vivara.videosessions.adapters.inbound.MembershipListener
import io.github.adrianrevilla009.vivara.videosessions.adapters.outbound.PersonalStore
import io.github.adrianrevilla009.vivara.videosessions.application.AccessLog
import io.github.adrianrevilla009.vivara.videosessions.application.AppointmentEvents
import io.github.adrianrevilla009.vivara.videosessions.application.Appointments
import io.github.adrianrevilla009.vivara.videosessions.application.BookAppointments
import io.github.adrianrevilla009.vivara.videosessions.application.CommandLog
import io.github.adrianrevilla009.vivara.videosessions.application.Consents
import io.github.adrianrevilla009.vivara.videosessions.application.HoldSessions
import io.github.adrianrevilla009.vivara.videosessions.application.KeepNotes
import io.github.adrianrevilla009.vivara.videosessions.application.KeepOffers
import io.github.adrianrevilla009.vivara.videosessions.application.Members
import io.github.adrianrevilla009.vivara.videosessions.application.Notes
import io.github.adrianrevilla009.vivara.videosessions.application.Offers
import io.github.adrianrevilla009.vivara.videosessions.application.RoomBook
import io.github.adrianrevilla009.vivara.videosessions.application.Rooms
import io.github.adrianrevilla009.vivara.videosessions.application.Rounds
import io.github.adrianrevilla009.vivara.videosessions.application.Work
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.videosessions"])
class VideoSessionsApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<VideoSessionsApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
@Suppress("LongParameterList") // the ports of each use case
class UseCases {
    @Bean
    fun time(): TimeSource = TimeSource.system()

    @Bean
    fun keepOffers(
        work: Work,
        offers: Offers,
        appointments: Appointments,
        members: Members,
        time: TimeSource,
    ) = KeepOffers(work, offers, appointments, members, time)

    @Bean
    fun bookAppointments(
        work: Work,
        log: CommandLog,
        offers: Offers,
        appointments: Appointments,
        members: Members,
        events: AppointmentEvents,
        time: TimeSource,
    ) = BookAppointments(work, log, offers, appointments, members, events, time)

    @Bean
    fun holdSessions(
        work: Work,
        appointments: Appointments,
        rooms: Rooms,
        book: RoomBook,
        rounds: Rounds,
        members: Members,
        events: AppointmentEvents,
        time: TimeSource,
    ) = HoldSessions(work, appointments, rooms, book, rounds, members, events, time)

    @Bean
    fun keepNotes(
        work: Work,
        appointments: Appointments,
        notes: Notes,
        consents: Consents,
        members: Members,
        access: AccessLog,
    ) = KeepNotes(work, appointments, notes, consents, members, access)
}

/** What this service writes and listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun appointmentTopic() = topic("vivara.video-sessions.appointment.v1")

    @Bean
    fun people() = topic(ConsentListener.TOPIC, "retention.ms" to "-1") // as the identity service creates it

    @Bean
    fun peopleDeadLetters() = topic("${ConsentListener.TOPIC}-dlt")

    @Bean
    fun memberships() = topic(MembershipListener.TOPIC)

    @Bean
    fun membershipsDeadLetters() = topic("${MembershipListener.TOPIC}-dlt")

    private fun topic(
        name: String,
        vararg settings: Pair<String, String>,
    ): NewTopic =
        TopicBuilder
            .name(name)
            .partitions(PARTITIONS)
            .configs(settings.toMap())
            .build()

    private companion object {
        const val PARTITIONS = 3
    }
}

/** The export and the erasure of a person's data. */
@Configuration(proxyBeanMethods = false)
class Privacy {
    @Bean
    fun personalData(
        jdbc: JdbcOperations,
        transaction: TenantTransaction,
        outbox: Outbox,
        book: BookAppointments,
        time: TimeSource,
    ): ErasableData =
        PersonalStore(
            jdbc,
            transaction,
            outbox,
        ) { tenant, person -> book.follow(tenant, person, here = false, offering = false, time.now()) }
}
