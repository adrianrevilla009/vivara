package io.github.adrianrevilla009.vivara.reference.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.idempotency.KeyReused
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.reference.application.CommandLog
import io.github.adrianrevilla009.vivara.reference.application.HandledEvents
import io.github.adrianrevilla009.vivara.reference.application.ItemEvents
import io.github.adrianrevilla009.vivara.reference.application.ItemView
import io.github.adrianrevilla009.vivara.reference.application.ItemViews
import io.github.adrianrevilla009.vivara.reference.application.Items
import io.github.adrianrevilla009.vivara.reference.application.TenantWork
import io.github.adrianrevilla009.vivara.reference.domain.Item
import io.github.adrianrevilla009.vivara.reference.domain.ItemId
import io.github.adrianrevilla009.vivara.reference.domain.ItemName
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Instant
import java.util.Optional

@SpringBootTest(
    classes = [PersistenceTest.App::class],
    properties = ["spring.flyway.locations=classpath:db/platform,classpath:db/migration"],
)
class PersistenceTest
    @Autowired
    constructor(
        private val work: TenantWork,
        private val items: Items,
        private val views: ItemViews,
        private val events: ItemEvents,
        private val log: CommandLog,
        private val handled: HandledEvents,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @ComponentScan
        class App

        private val tenant = TenantId.new()
        private val other = TenantId.new()

        private fun item(name: String = "Mat") =
            Item(
                ItemId(UuidV7.generate()),
                tenant,
                ItemName.of(name).getOrNull().shouldNotBeNull(),
                Instant.parse("2026-01-01T10:00:00.123Z"),
            )

        private fun find(
            tenant: TenantId,
            id: ItemId,
        ) = work.run(tenant) { Optional.ofNullable(items.find(id)) }.orElse(null)

        @Test
        fun `an item survives the database and stays invisible to other tenants`() {
            val item = item()
            work.run(tenant) {
                items.add(item)
                events.publish(item.registered())
            }

            find(tenant, item.id) shouldBe item
            find(other, item.id) shouldBe null
        }

        @Test
        fun `views page newest first within a tenant and saving again updates`() {
            val saved = List(3) { item("item $it") }.map { ItemView(it.id, it.name.value, it.registeredAt) }
            work.run(tenant) { saved.forEach { views.save(tenant, it) } }
            val renamed = saved[1].copy(name = "renamed")
            work.run(tenant) { views.save(tenant, renamed) }
            val newestFirst = listOf(saved[0], renamed, saved[2]).sortedByDescending { it.id.toString() }

            work.run(tenant) { views.newest(null, PageSize(2)) } shouldContainExactly newestFirst.take(2)
            work.run(tenant) { views.newest(newestFirst[1].id, PageSize(2)) } shouldContainExactly newestFirst.drop(2)
            work.run(other) { views.newest(null, PageSize(2)) }.shouldBeEmpty()
        }

        @Test
        fun `commands and events are handled once`() {
            val key = IdempotencyKey("some-key")
            val eventId = UuidV7.generate()

            fun once(what: String) =
                work.run(tenant) { log.once(tenant, key, Fingerprint.of(Actor.System, what)) { what } }

            once("a") shouldBe Outcome.success("a")
            once("b") shouldBe Outcome.failure(KeyReused)
            List(2) { work.run(tenant) { handled.firstTime(tenant, eventId) } } shouldBe listOf(true, false)
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
