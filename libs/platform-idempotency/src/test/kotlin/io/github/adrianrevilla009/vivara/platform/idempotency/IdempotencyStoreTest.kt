package io.github.adrianrevilla009.vivara.platform.idempotency

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@SpringBootTest(classes = [IdempotencyStoreTest.App::class])
class IdempotencyStoreTest
    @Autowired
    constructor(
        private val store: IdempotencyStore,
        private val jdbc: JdbcTemplate,
        private val transactions: TransactionTemplate,
    ) {
        @EnableAutoConfiguration
        class App

        private val tenant = TenantId.new()
        private val user = Actor.User(ActorId.new())
        private val key = IdempotencyKey("request-1")
        private val order = Fingerprint.of(user, "order", "1")
        private val runs = AtomicInteger()

        @BeforeEach
        fun clean() {
            TestPostgres.migrate("db/platform")
        }

        private fun <T : Any> asTenant(
            tenant: TenantId = this.tenant,
            work: () -> T,
        ): T =
            checkNotNull(
                transactions.execute {
                    jdbc.queryForObject("SELECT set_config('app.tenant_id', ?, true)", String::class.java, "$tenant")
                    work()
                },
            )

        private fun run(
            fingerprint: Fingerprint = order,
            tenant: TenantId = this.tenant,
        ) = asTenant(tenant) { store.once(tenant, key, fingerprint) { "result ${runs.incrementAndGet()}" } }

        @Test
        fun `a retry returns the first result without running again`() {
            run() shouldBe Outcome.success("result 1")
            run() shouldBe Outcome.success("result 1")
            runs.get() shouldBe 1
        }

        @Test
        fun `the key is refused for a different command`() {
            run()

            run(Fingerprint.of(user, "order", "2")) shouldBe Outcome.failure(KeyReused)
            runs.get() shouldBe 1
        }

        @Test
        fun `another tenant may use the same key`() {
            run()

            run(tenant = TenantId.new()) shouldBe Outcome.success("result 2")
        }

        @Test
        fun `a failed command frees its key`() {
            shouldThrow<IllegalStateException> { asTenant { store.once(tenant, key, order) { error("boom") } } }

            run() shouldBe Outcome.success("result 1")
        }

        @Test
        fun `a refusal frees its key, a success is remembered`() {
            fun attempt(
                answer: Outcome<String, String>,
                fingerprint: Fingerprint = order,
            ) = asTenant { store.onceUnlessRefused(tenant, key, fingerprint, "reused") { answer } }

            attempt(Outcome.failure("full")) shouldBe Outcome.failure("full")
            attempt(Outcome.success("done")) shouldBe Outcome.success("done")
            attempt(Outcome.failure("full")) shouldBe Outcome.success("done")
            attempt(Outcome.success("x"), Fingerprint.of(user, "other")) shouldBe Outcome.failure("reused")
        }

        @Test
        fun `a concurrent retry waits for the first attempt`() {
            val started = CountDownLatch(1)
            val finish = CountDownLatch(1)
            val first =
                CompletableFuture.supplyAsync {
                    asTenant {
                        store.once(tenant, key, order) {
                            started.countDown()
                            finish.await(10, TimeUnit.SECONDS)
                            "slow ${runs.incrementAndGet()}"
                        }
                    }
                }
            started.await(10, TimeUnit.SECONDS)
            val second = CompletableFuture.supplyAsync { run() }
            finish.countDown()

            first.get(10, TimeUnit.SECONDS) shouldBe Outcome.success("slow 1")
            second.get(10, TimeUnit.SECONDS) shouldBe Outcome.success("slow 1")
        }

        @Test
        fun `keys older than a week are forgotten`() {
            run()
            asTenant { jdbc.update("UPDATE idempotency_key SET created_at = now() - interval '8 days'") }

            run() shouldBe Outcome.success("result 2")
        }

        @Test
        fun `keys have a safe format and fingerprints separate their parts`() {
            listOf("short", "with space", "x".repeat(129)).forEach {
                shouldThrow<IllegalArgumentException> { IdempotencyKey(it) }
            }
            IdempotencyKey("x".repeat(128)).toString().length shouldBe 128
            // In a list, as in a log line, the key is boxed and still reads as its text.
            listOf(key).toString() shouldBe "[request-1]"
            Fingerprint.of(user, "ab", "c") shouldNotBe Fingerprint.of(user, "a", "bc")
            Fingerprint.of(user, "a") shouldNotBe Fingerprint.of(Actor.User(ActorId.new()), "a")
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
