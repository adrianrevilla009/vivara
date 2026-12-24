package io.github.adrianrevilla009.vivara.tenant.bootstrap

import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.tenant.adapters.inbound.SubscriptionListener
import io.github.adrianrevilla009.vivara.tenant.adapters.inbound.TokenClaimsListener
import io.github.adrianrevilla009.vivara.tenant.adapters.outbound.PersonalStore
import io.github.adrianrevilla009.vivara.tenant.application.Access
import io.github.adrianrevilla009.vivara.tenant.application.Accounts
import io.github.adrianrevilla009.vivara.tenant.application.ActiveTenant
import io.github.adrianrevilla009.vivara.tenant.application.Announcer
import io.github.adrianrevilla009.vivara.tenant.application.CommandLog
import io.github.adrianrevilla009.vivara.tenant.application.EraseMembers
import io.github.adrianrevilla009.vivara.tenant.application.FollowBilling
import io.github.adrianrevilla009.vivara.tenant.application.InvitationMail
import io.github.adrianrevilla009.vivara.tenant.application.Invitations
import io.github.adrianrevilla009.vivara.tenant.application.Inviter
import io.github.adrianrevilla009.vivara.tenant.application.JoinTenant
import io.github.adrianrevilla009.vivara.tenant.application.ManageInvitations
import io.github.adrianrevilla009.vivara.tenant.application.ManageMembers
import io.github.adrianrevilla009.vivara.tenant.application.Members
import io.github.adrianrevilla009.vivara.tenant.application.OperateTenants
import io.github.adrianrevilla009.vivara.tenant.application.Secrets
import io.github.adrianrevilla009.vivara.tenant.application.SentMails
import io.github.adrianrevilla009.vivara.tenant.application.Stores
import io.github.adrianrevilla009.vivara.tenant.application.TenantEvents
import io.github.adrianrevilla009.vivara.tenant.application.Tenants
import io.github.adrianrevilla009.vivara.tenant.application.Trail
import io.github.adrianrevilla009.vivara.tenant.application.Work
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.KafkaAdmin

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.tenant"])
class TenantApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<TenantApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
class UseCases {
    private val time = TimeSource.system()

    @Bean
    fun stores(
        tenants: Tenants,
        members: Members,
        invitations: Invitations,
    ) = Stores(tenants, members, invitations)

    @Bean
    fun announcer(
        events: TenantEvents,
        trail: Trail,
    ) = Announcer(events, trail)

    @Bean
    fun access(
        work: Work,
        stores: Stores,
    ) = Access(work, stores)

    @Bean
    fun inviter(
        stores: Stores,
        mail: InvitationMail,
        sent: SentMails,
        secrets: Secrets,
        trail: Trail,
    ) = Inviter(stores.invitations, mail, sent, secrets, trail, time)

    @Bean
    fun operateTenants(
        work: Work,
        log: CommandLog,
        stores: Stores,
        inviter: Inviter,
        announcer: Announcer,
    ) = OperateTenants(work, log, stores, inviter, announcer, time)

    @Bean
    fun followBilling(
        work: Work,
        stores: Stores,
        announcer: Announcer,
    ) = FollowBilling(work, stores.tenants, announcer)

    @Bean
    fun manageMembers(
        access: Access,
        stores: Stores,
        inviter: Inviter,
        announcer: Announcer,
    ) = ManageMembers(access, stores, inviter, announcer)

    @Bean
    fun manageInvitations(
        access: Access,
        stores: Stores,
        log: CommandLog,
        inviter: Inviter,
    ) = ManageInvitations(access, stores, log, inviter, time)

    @Bean
    fun joinTenant(
        work: Work,
        stores: Stores,
        announcer: Announcer,
    ) = JoinTenant(work, stores, announcer, time)

    @Bean
    fun activeTenant(
        work: Work,
        stores: Stores,
        accounts: Accounts,
    ) = ActiveTenant(work, stores, accounts)
}

/** The export and the erasure of what is held about a person. */
@Configuration(proxyBeanMethods = false)
class Privacy {
    @Bean
    fun eraseMembers(
        work: Work,
        stores: Stores,
        inviter: Inviter,
        announcer: Announcer,
        accounts: Accounts,
    ) = EraseMembers(work, stores, inviter, announcer, accounts)

    @Bean
    fun personalData(
        jdbc: JdbcOperations,
        transaction: TenantTransaction,
        outbox: Outbox,
        members: EraseMembers,
    ): ErasableData = PersonalStore(jdbc, transaction, outbox, members)
}

/** Topics this service owns, created at start-up when the broker does not have them. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun ownedTopics() =
        KafkaAdmin.NewTopics(
            topic(TokenClaimsListener.TENANTS),
            topic("${TokenClaimsListener.TENANTS}-dlt"),
            topic(TokenClaimsListener.MEMBERSHIPS),
            topic("${TokenClaimsListener.MEMBERSHIPS}-dlt"),
            topic(SubscriptionListener.TOPIC),
            topic("${SubscriptionListener.TOPIC}-dlt"),
        )

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}
