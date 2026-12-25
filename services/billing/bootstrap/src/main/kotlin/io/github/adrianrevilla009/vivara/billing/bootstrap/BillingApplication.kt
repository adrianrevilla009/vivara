package io.github.adrianrevilla009.vivara.billing.bootstrap

import io.github.adrianrevilla009.vivara.billing.adapters.inbound.CreditRequestListener
import io.github.adrianrevilla009.vivara.billing.adapters.inbound.MembershipListener
import io.github.adrianrevilla009.vivara.billing.adapters.inbound.SigningSecrets
import io.github.adrianrevilla009.vivara.billing.adapters.outbound.PersonalStore
import io.github.adrianrevilla009.vivara.billing.adapters.outbound.StripeProperties
import io.github.adrianrevilla009.vivara.billing.application.Accounts
import io.github.adrianrevilla009.vivara.billing.application.BillingEvents
import io.github.adrianrevilla009.vivara.billing.application.BookingPayments
import io.github.adrianrevilla009.vivara.billing.application.Books
import io.github.adrianrevilla009.vivara.billing.application.Changes
import io.github.adrianrevilla009.vivara.billing.application.CheckBooks
import io.github.adrianrevilla009.vivara.billing.application.Checkout
import io.github.adrianrevilla009.vivara.billing.application.CommandLog
import io.github.adrianrevilla009.vivara.billing.application.EndMemberships
import io.github.adrianrevilla009.vivara.billing.application.Facts
import io.github.adrianrevilla009.vivara.billing.application.Invoices
import io.github.adrianrevilla009.vivara.billing.application.KeepCredits
import io.github.adrianrevilla009.vivara.billing.application.Ledger
import io.github.adrianrevilla009.vivara.billing.application.Memberships
import io.github.adrianrevilla009.vivara.billing.application.News
import io.github.adrianrevilla009.vivara.billing.application.PayoutAccounts
import io.github.adrianrevilla009.vivara.billing.application.Products
import io.github.adrianrevilla009.vivara.billing.application.Purchases
import io.github.adrianrevilla009.vivara.billing.application.RunAccount
import io.github.adrianrevilla009.vivara.billing.application.SellProducts
import io.github.adrianrevilla009.vivara.billing.application.SettleBookings
import io.github.adrianrevilla009.vivara.billing.application.TakeNews
import io.github.adrianrevilla009.vivara.billing.application.TakePlanNews
import io.github.adrianrevilla009.vivara.billing.application.TenantPlans
import io.github.adrianrevilla009.vivara.billing.application.Trail
import io.github.adrianrevilla009.vivara.billing.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.billing"])
class BillingApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<BillingApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
@Suppress("LongParameterList") // the ports of each use case
class UseCases {
    @Bean
    fun signingSecrets(properties: StripeProperties) =
        SigningSecrets(properties.platformSecret, properties.accountsSecret)

    @Bean
    fun books(
        purchases: Purchases,
        memberships: Memberships,
        ledger: Ledger,
        invoices: Invoices,
    ) = Books(purchases, memberships, ledger, invoices)

    @Bean
    fun sellProducts(
        work: Work,
        log: CommandLog,
        products: Products,
        accounts: Accounts,
        books: Books,
        checkout: Checkout,
        trail: Trail,
    ) = SellProducts(work, log, products, accounts, books, checkout, trail, TimeSource.system())

    @Bean
    fun keepCredits(
        work: Work,
        log: CommandLog,
        books: Books,
        accounts: Accounts,
        changes: Changes,
        trail: Trail,
    ) = KeepCredits(work, log, books, accounts, changes, trail, TimeSource.system())

    @Bean
    fun settleBookings(
        work: Work,
        payments: BookingPayments,
        books: Books,
        events: BillingEvents,
    ) = SettleBookings(work, payments, books, events, TimeSource.system())

    @Bean
    fun takeNews(
        work: Work,
        news: News,
        accounts: Accounts,
        books: Books,
        facts: Facts,
        payouts: PayoutAccounts,
        plans: TakePlanNews,
    ) = TakeNews(work, news, accounts, books, facts, payouts, plans, TimeSource.system())

    @Bean
    fun takePlanNews(
        work: Work,
        news: News,
        plans: TenantPlans,
        books: Books,
        facts: Facts,
        changes: Changes,
        events: BillingEvents,
    ) = TakePlanNews(work, news, plans, books.invoices, facts, changes, events, TimeSource.system())

    @Bean
    fun runAccount(
        work: Work,
        accounts: Accounts,
        plans: TenantPlans,
        invoices: Invoices,
        payouts: PayoutAccounts,
        checkout: Checkout,
        changes: Changes,
        events: BillingEvents,
        trail: Trail,
    ) = RunAccount(work, accounts, plans, invoices, payouts, checkout, changes, events, trail, TimeSource.system())

    @Bean
    fun checkBooks(
        work: Work,
        accounts: Accounts,
        books: Books,
        facts: Facts,
        changes: Changes,
        take: TakeNews,
        trail: Trail,
    ) = CheckBooks(work, accounts, books, facts, changes, take, trail)
}

/** What this service listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun creditRequests() = topic(CreditRequestListener.TOPIC)

    @Bean
    fun creditRequestDeadLetters() = topic("${CreditRequestListener.TOPIC}-dlt")

    @Bean
    fun members() = topic(MembershipListener.TOPIC)

    @Bean
    fun memberDeadLetters() = topic("${MembershipListener.TOPIC}-dlt")

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}

/** The export and the erasure of a person's data. */
@Configuration(proxyBeanMethods = false)
class Privacy {
    @Bean
    fun endMemberships(
        work: Work,
        accounts: Accounts,
        memberships: Memberships,
        changes: Changes,
    ) = EndMemberships(work, accounts, memberships, changes)

    @Bean
    fun personalData(
        jdbc: JdbcOperations,
        transaction: TenantTransaction,
        outbox: Outbox,
        end: EndMemberships,
    ): ErasableData = PersonalStore(jdbc, transaction, outbox, end::of)
}
