package io.github.adrianrevilla009.vivara.booking.bootstrap

import io.github.adrianrevilla009.vivara.booking.adapters.inbound.CreditAnswerListener
import io.github.adrianrevilla009.vivara.booking.adapters.inbound.MembershipListener
import io.github.adrianrevilla009.vivara.booking.adapters.outbound.PersonalStore
import io.github.adrianrevilla009.vivara.booking.application.BookClasses
import io.github.adrianrevilla009.vivara.booking.application.BookingEvents
import io.github.adrianrevilla009.vivara.booking.application.Bookings
import io.github.adrianrevilla009.vivara.booking.application.ClassLists
import io.github.adrianrevilla009.vivara.booking.application.ClassTypes
import io.github.adrianrevilla009.vivara.booking.application.Codes
import io.github.adrianrevilla009.vivara.booking.application.CommandLog
import io.github.adrianrevilla009.vivara.booking.application.KeepPlaces
import io.github.adrianrevilla009.vivara.booking.application.Members
import io.github.adrianrevilla009.vivara.booking.application.Places
import io.github.adrianrevilla009.vivara.booking.application.PlanClasses
import io.github.adrianrevilla009.vivara.booking.application.Planning
import io.github.adrianrevilla009.vivara.booking.application.Plans
import io.github.adrianrevilla009.vivara.booking.application.Policies
import io.github.adrianrevilla009.vivara.booking.application.RunClasses
import io.github.adrianrevilla009.vivara.booking.application.Sessions
import io.github.adrianrevilla009.vivara.booking.application.SettlePayments
import io.github.adrianrevilla009.vivara.booking.application.Till
import io.github.adrianrevilla009.vivara.booking.application.Timetable
import io.github.adrianrevilla009.vivara.booking.application.Trail
import io.github.adrianrevilla009.vivara.booking.application.WeeklyClasses
import io.github.adrianrevilla009.vivara.booking.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import org.apache.kafka.clients.admin.NewTopic
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.booking"])
class BookingApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<BookingApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
@Suppress("LongParameterList") // the ports of each use case
class UseCases {
    @Bean
    fun classLists(
        sessions: Sessions,
        bookings: Bookings,
        events: BookingEvents,
        till: Till,
    ) = ClassLists(sessions, bookings, events, till, TimeSource.system())

    @Bean
    fun settlePayments(
        work: Work,
        lists: ClassLists,
        bookings: Bookings,
    ) = SettlePayments(work, lists, bookings, TimeSource.system()) { booking, failure ->
        LoggerFactory.getLogger(SettlePayments::class.java).error("The booking {} cannot be settled", booking, failure)
    }

    @Bean
    fun plans(
        places: Places,
        types: ClassTypes,
        weekly: WeeklyClasses,
        sessions: Sessions,
        policies: Policies,
    ) = Plans(places, types, weekly, sessions, policies)

    @Bean
    fun planning(
        work: Work,
        log: CommandLog,
        places: Places,
    ) = Planning(work, log, places)

    @Bean
    fun keepPlaces(
        work: Work,
        planning: Planning,
        plans: Plans,
        trail: Trail,
    ) = KeepPlaces(work, planning, plans, trail, TimeSource.system())

    @Bean
    fun planClasses(
        work: Work,
        planning: Planning,
        plans: Plans,
        lists: ClassLists,
        trail: Trail,
    ) = PlanClasses(work, planning, plans, lists, trail, TimeSource.system())

    @Bean
    fun bookClasses(
        work: Work,
        log: CommandLog,
        lists: ClassLists,
        bookings: Bookings,
        policies: Policies,
        members: Members,
        timetable: Timetable,
        codes: Codes,
    ) = BookClasses(work, log, lists, bookings, policies, members, timetable, codes, TimeSource.system())

    @Bean
    fun runClasses(
        work: Work,
        log: CommandLog,
        lists: ClassLists,
        bookings: Bookings,
        members: Members,
        timetable: Timetable,
        trail: Trail,
        codes: Codes,
    ) = RunClasses(work, log, lists, bookings, members, timetable, trail, codes, TimeSource.system())
}

/** What this service writes and listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun bookings() = topic("vivara.booking.booking.v1")

    @Bean
    fun members() = topic(MembershipListener.TOPIC)

    @Bean
    fun memberDeadLetters() = topic("${MembershipListener.TOPIC}-dlt")

    @Bean
    fun creditAnswers() = topic(CreditAnswerListener.TOPIC)

    @Bean
    fun creditAnswerDeadLetters() = topic("${CreditAnswerListener.TOPIC}-dlt")

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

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
        book: BookClasses,
    ): ErasableData =
        PersonalStore(
            jdbc,
            transaction,
            outbox,
        ) { tenant, person -> book.follow(tenant, person, here = false, TimeSource.system().now()) }
}
