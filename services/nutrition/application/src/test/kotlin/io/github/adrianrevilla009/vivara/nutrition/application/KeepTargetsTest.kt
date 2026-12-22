package io.github.adrianrevilla009.vivara.nutrition.application

import io.github.adrianrevilla009.vivara.nutrition.domain.DailyGoal
import io.github.adrianrevilla009.vivara.nutrition.domain.NutrientKey
import io.github.adrianrevilla009.vivara.nutrition.domain.Target
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

class KeepTargetsTest {
    private val time = SteppableTimeSource(Instant.parse("2026-12-01T12:00:00Z"))
    private val notebook = Notebook()
    private val cupboard = Cupboard()
    private val events = mutableListOf<TargetChanged>()
    private val targets = KeepTargets(notebook, cupboard, notebook, events::add, time)
    private val diary =
        KeepDiary(
            notebook,
            notebook,
            { null },
            Book(notebook, notebook, {}, { _, _, _ -> }, cupboard, cupboard),
            time,
        )
    private val ana = ActorId.new()
    private val context = RequestContext(TenantId.new(), Actor.User(ana))
    private val monday = LocalDate.of(2026, 11, 30)

    private fun goal(energy: Int) =
        DailyGoal.of(
            listOf(NutrientKey.PROTEIN, NutrientKey.CARBOHYDRATE, NutrientKey.FAT)
                .associateWith { 50.toBigDecimal() } + (NutrientKey.ENERGY to energy.toBigDecimal()),
        )!!

    private fun targetOn(date: LocalDate) =
        diary
            .day(context, date)
            .target
            ?.goal
            ?.nutrients
            ?.get(NutrientKey.ENERGY)
            ?.toInt()

    @Test
    fun `a day is compared with the target that held on it`() {
        targets.set(context, Target(monday, goal(2000))) shouldBe Outcome.success(Unit)
        targets.set(context, Target(monday.plusDays(7), goal(1800))) shouldBe Outcome.success(Unit)

        listOf(-1L, 0, 6, 7, 100).map { targetOn(monday.plusDays(it)) } shouldContainExactly
            listOf(null, 2000, 2000, 1800, 1800)

        targets.remove(context, monday.plusDays(7)) shouldBe Outcome.success(Unit)
        targetOn(monday.plusDays(7)) shouldBe 2000
        targets.remove(context, monday.plusDays(7)) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        events shouldContainExactly
            listOf(
                TargetChanged(context.tenantId, ana, monday, goal(2000), 1, time.now()),
                TargetChanged(context.tenantId, ana, monday.plusDays(7), goal(1800), 2, time.now()),
                TargetChanged(context.tenantId, ana, monday.plusDays(7), null, 3, time.now()),
            )
    }

    @Test
    fun `without the consent a target can only be removed`() {
        targets.set(context, Target(monday, goal(2000)))
        notebook.agreed = null

        targets.set(context, Target(monday, goal(1800))) shouldBe Outcome.failure(Refusal.NO_CONSENT)
        targetOn(monday) shouldBe 2000
        targets.remove(context, monday) shouldBe Outcome.success(Unit)
        targetOn(monday) shouldBe null
    }
}
