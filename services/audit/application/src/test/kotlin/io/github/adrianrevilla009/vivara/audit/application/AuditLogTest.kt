package io.github.adrianrevilla009.vivara.audit.application

import io.github.adrianrevilla009.vivara.audit.domain.ActorType
import io.github.adrianrevilla009.vivara.audit.domain.AuditEntry
import io.github.adrianrevilla009.vivara.audit.domain.Category
import io.github.adrianrevilla009.vivara.audit.domain.EntryId
import io.github.adrianrevilla009.vivara.audit.domain.RecordedActor
import io.github.adrianrevilla009.vivara.audit.domain.Target
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

class AuditLogTest {
    private val time = SteppableTimeSource(Instant.parse("2026-12-22T10:00:00Z"))
    private val ids = UuidV7(time)
    private val store = InMemoryEntries()
    private val log = AuditLog(store, store, time)
    private val a = TenantId.new()
    private val b = TenantId.new()

    /** Sees one tenant at a time, as row-level security does. */
    private class InMemoryEntries :
        TenantWork,
        Entries {
        private val all = mutableListOf<AuditEntry>()
        private var tenant: TenantId? = null

        override fun <T : Any> run(
            tenant: TenantId,
            work: () -> T,
        ): T {
            this.tenant = tenant
            return work()
        }

        override fun append(entry: AuditEntry) {
            check(entry.tenantId == tenant)
            if (all.none { it.id == entry.id }) all += entry
        }

        override fun newest(
            after: EntryId?,
            limit: PageSize,
        ) = all
            .filter { it.tenantId == tenant && (after == null || it.id.toString() < after.toString()) }
            .sortedByDescending { it.id.toString() }
            .take(limit.value)
    }

    private fun entry(
        tenant: TenantId,
        action: String,
    ): AuditEntry {
        time.advance(java.time.Duration.ofSeconds(1))
        val actor = RecordedActor(ActorType.SYSTEM, "system")
        return AuditEntry(
            EntryId(ids.next()),
            tenant,
            Category.CHANGE,
            actor,
            action,
            Target("t", "1"),
            emptyMap(),
            time.now(),
        )
    }

    @Test
    fun `a tenant reads its own entries, newest first, page by page`() {
        listOf("one", "two", "three").forEach { log.append(entry(a, it)) }
        log.append(entry(b, "foreign"))

        val first = log.read(a, null, PageSize(2))
        val second = log.read(a, first.next?.let { EntryId.parse(it.value) }, PageSize(2))

        first.items.map { it.action } shouldContainExactly listOf("three", "two")
        second.items.map { it.action } shouldContainExactly listOf("one")
        second.next shouldBe null
        log.read(TenantId.new(), null, PageSize(2)).items.shouldBeEmpty()
    }

    @Test
    fun `an operator's look is recorded in the trail they looked at`() {
        val operator = Actor.Operator(ActorId.new())
        log.append(entry(a, "one"))
        time.advance(java.time.Duration.ofSeconds(1))

        log.readAsOperator(operator, a, null, PageSize(5)).items.map { it.action } shouldContainExactly listOf("one")

        val look = log.read(a, null, PageSize(1)).items.single()
        look.action shouldBe "audit.read"
        look.category shouldBe Category.ACCESS
        look.actor shouldBe RecordedActor(ActorType.OPERATOR, "${operator.id}")
        look.target shouldBe Target("tenant", "$a")
        look.occurredAt shouldBe time.now()
        log.read(b, null, PageSize(1)).items.shouldBeEmpty()
    }
}
