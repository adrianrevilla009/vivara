package io.github.adrianrevilla009.vivara.platform.persistence

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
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

        @Test
        fun `database errors do not show the row`() {
            jdbc.execute("ALTER TABLE thing ADD CHECK (length(name) < 20)")

            val failure =
                shouldThrow<DataAccessException> { transaction.execute(a) { insert(a, "a private thing, too long") } }

            failure.stackTraceToString() shouldContain "thing_name_check"
            failure.stackTraceToString() shouldNotContain "private"
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
