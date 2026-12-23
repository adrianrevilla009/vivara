package io.github.adrianrevilla009.vivara.platform.persistence

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

@SpringBootTest(classes = [TenantTransactionTest.App::class])
class TenantTransactionTest
    @Autowired
    constructor(
        private val transaction: TenantTransaction,
        private val jdbc: JdbcTemplate,
    ) {
        @EnableAutoConfiguration
        class App

        private val a = TenantId.new()
        private val b = TenantId.new()
        private val operator = Actor.Operator(ActorId.new())

        @BeforeEach
        fun table() {
            jdbc.execute(
                """
                DROP TABLE IF EXISTS thing;
                CREATE TABLE thing (tenant_id uuid NOT NULL, name text NOT NULL);
                ALTER TABLE thing ENABLE ROW LEVEL SECURITY;
                ALTER TABLE thing FORCE ROW LEVEL SECURITY;
                CREATE POLICY tenant ON thing
                  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
                """.trimIndent(),
            )
        }

        private fun insert(
            tenant: TenantId,
            name: String,
        ) = jdbc.update("INSERT INTO thing VALUES (?, ?)", tenant.value, name)

        private fun names() = jdbc.queryForList("SELECT name FROM thing", String::class.java)

        @Test
        fun `a tenant sees and writes only its own rows`() {
            transaction.execute(a) { insert(a, "of a") }
            transaction.execute(b) { insert(b, "of b") }

            transaction.execute(a) { names() } shouldContainExactly listOf("of a")
            shouldThrow<DataAccessException> { transaction.execute(a) { insert(b, "forged") } }
        }

        @Test
        fun `without a tenant nothing is visible, also after one was bound`() {
            transaction.execute(a) { insert(a, "of a") }

            names().shouldBeEmpty()
        }

        @Test
        fun `a failure rolls everything back`() {
            shouldThrow<IllegalStateException> {
                transaction.execute(a) {
                    insert(a, "lost")
                    error("boom")
                }
            }

            transaction.execute(a) { names() }.shouldBeEmpty()
        }

        @Test
        fun `nested work joins the transaction of the same tenant and refuses another`() {
            transaction.execute(a) { transaction.execute(a) { insert(a, "nested") } }

            transaction.execute(a) { names() } shouldContainExactly listOf("nested")
            shouldThrow<IllegalStateException> { transaction.execute(a) { transaction.execute(b) { 1 } } }
        }

        /** Lets people see rows named after them, and operators see everything. */
        private fun openToPeopleAndOperators() =
            jdbc.execute(
                """
                CREATE POLICY person ON thing FOR SELECT USING (name = current_setting('app.person_id', true));
                CREATE POLICY operator ON thing FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');
                """.trimIndent(),
            )

        @Test
        fun `a person sees their own rows in every tenant and changes none`() {
            openToPeopleAndOperators()
            val person = ActorId.new()
            listOf(a, b).forEach { transaction.execute(it) { insert(it, "$person") } }
            transaction.execute(a) { insert(a, "someone else") }

            transaction.executeAs(person) { names() } shouldContainExactly listOf("$person", "$person")
            transaction.executeAs(person) { jdbc.update("DELETE FROM thing") } shouldBe 0
            transaction.executeAs(ActorId.new()) { names() }.shouldBeEmpty()
        }

        @Test
        fun `a policy can ask for tenant and person at once`() {
            jdbc.execute("ALTER POLICY tenant ON thing USING ($BOTH)")
            val (ana, ben) = ActorId.new() to ActorId.new()
            transaction.execute(a, ana) { insert(a, "$ana") }

            transaction.execute(a, ana) { names() } shouldContainExactly listOf("$ana")
            transaction.execute(a, ben) { names() }.shouldBeEmpty()
            transaction.execute(b, ana) { names() }.shouldBeEmpty()
            transaction.execute(a) { names() }.shouldBeEmpty()
            shouldThrow<IllegalStateException> {
                transaction.execute(a, ana) { transaction.execute(a, ben) { 1 } }
            }
        }

        @Test
        fun `reading across tenants is explicit, read-only and never joins a tenant's transaction`() {
            openToPeopleAndOperators()
            transaction.execute(a) { insert(a, "of a") }
            transaction.execute(b) { insert(b, "of b") }

            transaction.executeAcrossTenants(operator) { names() } shouldContainExactly listOf("of a", "of b")
            transaction.executeAcrossTenants(Actor.System) { names() } shouldContainExactly listOf("of a", "of b")
            transaction.executeAcrossTenants(operator) { jdbc.update("DELETE FROM thing") } shouldBe 0
            shouldThrow<IllegalStateException> {
                transaction.execute(
                    a,
                ) { transaction.executeAcrossTenants(operator) { 1 } }
            }
            names().shouldBeEmpty()
        }

        @Test
        fun `what belongs to no tenant is written as the platform`() {
            transaction.executeAs(ActorId.new()) { insert(TenantId.PLATFORM, "global") }

            transaction.execute(TenantId.PLATFORM) { names() } shouldContainExactly listOf("global")
        }

        @Test
        fun `a policy on the person keeps people apart among the rows of the platform`() {
            jdbc.execute(
                """
                DROP POLICY tenant ON thing;
                CREATE POLICY person ON thing USING (name = current_setting('app.person_id', true));
                """.trimIndent(),
            )
            val (ana, ben) = ActorId.new() to ActorId.new()
            listOf(ana, ben).forEach { transaction.executeAs(it) { insert(TenantId.PLATFORM, "$it") } }

            transaction.executeAs(ana) { names() } shouldContainExactly listOf("$ana")
            transaction.executeAs(ana) { jdbc.update("DELETE FROM thing WHERE name = ?", "$ben") } shouldBe 0
            shouldThrow<DataAccessException> { transaction.executeAs(ana) { insert(TenantId.PLATFORM, "$ben") } }
        }

        @Test
        fun `database errors do not show the row`() {
            jdbc.execute("ALTER TABLE thing ADD CHECK (length(name) < 20)")

            val failure =
                shouldThrow<DataAccessException> { transaction.execute(a) { insert(a, "a private thing, too long") } }

            failure.stackTraceToString() shouldContain "thing_name_check"
            failure.stackTraceToString() shouldNotContain "private"
        }

        companion object {
            private const val BOTH =
                "tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid " +
                    "AND name = current_setting('app.person_id', true)"

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
