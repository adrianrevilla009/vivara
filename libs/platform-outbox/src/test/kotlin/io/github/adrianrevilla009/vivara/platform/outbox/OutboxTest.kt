package io.github.adrianrevilla009.vivara.platform.outbox

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanContext
import io.opentelemetry.api.trace.TraceFlags
import io.opentelemetry.api.trace.TraceState
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.support.TransactionTemplate

@SpringBootTest(classes = [OutboxTest.App::class])
class OutboxTest
    @Autowired
    constructor(
        private val outbox: Outbox,
        private val inbox: Inbox,
        private val jdbc: JdbcTemplate,
        private val transactions: TransactionTemplate,
    ) {
        @EnableAutoConfiguration
        class App

        private val tenant = TenantId.new()

        @BeforeEach
        fun prepare() {
            TestPostgres.migrate("db/platform")
            jdbc.queryForList("SELECT pg_create_logical_replication_slot('$SLOT', 'test_decoding')")
        }

        @AfterEach
        fun dropSlot() {
            jdbc.queryForList("SELECT pg_drop_replication_slot('$SLOT')")
        }

        private fun <T : Any> asTenant(work: () -> T): T =
            checkNotNull(
                transactions.execute {
                    jdbc.queryForObject("SELECT set_config('app.tenant_id', ?, true)", String::class.java, "$tenant")
                    work()
                },
            )

        private fun event() =
            OutboxEvent(UuidV7.generate(), tenant, "shop.order.v1", "order-1", "OrderPlaced", byteArrayOf(1, 2, 3))

        /** What Debezium would read: the inserts in the write-ahead log. */
        private fun inserts(): List<String> =
            jdbc
                .queryForList("SELECT data FROM pg_logical_slot_get_changes('$SLOT', NULL, NULL)", String::class.java)
                .filterNotNull()
                .filter { "public.outbox: INSERT" in it }

        @Test
        fun `an event reaches the log once and leaves the table empty`() {
            val event = event()

            asTenant { outbox.append(event) }

            val insert = inserts().shouldHaveSize(1).single()
            insert shouldContain event.id.toString()
            insert shouldContain "aggregatetype[text]:'shop.order.v1'"
            insert shouldContain "\\x010203"
            insert shouldContain "traceparent[text]:null"
            asTenant { jdbc.queryForList("SELECT id FROM outbox") }.shouldBeEmpty()
        }

        @Test
        fun `the event carries the current trace`() {
            val context =
                SpanContext.create(
                    "0af7651916cd43dd8448eb211c80319c",
                    "b7ad6b7169203331",
                    TraceFlags.getSampled(),
                    TraceState.getDefault(),
                )

            Span.wrap(context).makeCurrent().use { asTenant { outbox.append(event()) } }

            inserts().single() shouldContain "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01"
        }

        @Test
        fun `a rolled back change publishes nothing`() {
            shouldThrow<IllegalStateException> {
                asTenant {
                    outbox.append(event())
                    error("boom")
                }
            }

            inserts().shouldBeEmpty()
        }

        @Test
        fun `only inserts of the outbox are published`() {
            val row = jdbc.queryForMap("SELECT * FROM pg_publication WHERE pubname = 'outbox'")

            row["pubinsert"] shouldBe true
            row["pubdelete"] shouldBe false
            jdbc
                .queryForObject("SELECT tablename FROM pg_publication_tables", String::class.java)
                .orEmpty() shouldNotContain "inbox"
        }

        @Test
        fun `the inbox accepts an event once per consumer`() {
            val id = UuidV7.generate()

            asTenant { inbox.firstTime("a", tenant, id) } shouldBe true
            asTenant { inbox.firstTime("a", tenant, id) } shouldBe false
            asTenant { inbox.firstTime("b", tenant, id) } shouldBe true
        }

        @Test
        fun `a failed handler may see the event again, and old entries are purged`() {
            val id = UuidV7.generate()
            shouldThrow<IllegalStateException> {
                asTenant {
                    inbox.firstTime("a", tenant, id)
                    error("boom")
                }
            }
            asTenant { inbox.firstTime("a", tenant, id) } shouldBe true

            asTenant { jdbc.update("UPDATE inbox SET received_at = now() - interval '31 days'") }
            asTenant { inbox.firstTime("a", tenant, UuidV7.generate()) }
            asTenant { jdbc.queryForList("SELECT event_id FROM inbox") } shouldHaveSize 1
        }

        companion object {
            private const val SLOT = "outbox_test"

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
