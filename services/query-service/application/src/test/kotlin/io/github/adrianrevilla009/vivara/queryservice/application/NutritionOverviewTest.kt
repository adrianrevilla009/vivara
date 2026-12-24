package io.github.adrianrevilla009.vivara.queryservice.application

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.queryservice.domain.DiaryDay
import io.github.adrianrevilla009.vivara.queryservice.domain.NutrientKey
import io.github.adrianrevilla009.vivara.queryservice.domain.Nutrients
import io.github.adrianrevilla009.vivara.queryservice.domain.Period
import io.github.adrianrevilla009.vivara.queryservice.domain.Target
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

class NutritionOverviewTest {
    private var current: Pair<TenantId, ActorId>? = null
    private val days = mutableMapOf<Pair<TenantId, ActorId>, MutableList<DiaryDay>>()
    private val targets = mutableMapOf<Pair<TenantId, ActorId>, MutableList<Target>>()
    private val reads = mutableListOf<String>()
    private val work =
        object : Work {
            override fun <T : Any> run(
                tenant: TenantId,
                person: ActorId,
                work: () -> T,
            ): T {
                current = tenant to person
                // Like the transaction of the service, which takes a missing answer for a failure.
                return requireNotNull<T>(work())
            }
        }
    private val view =
        object : NutritionView {
            override fun save(day: DiaryDay) {
                days.getOrPut(current!!) { mutableListOf() } += day
            }

            override fun save(target: Target) {
                targets.getOrPut(current!!) { mutableListOf() } += target
            }

            override fun daysIn(period: Period) = days[current].orEmpty()

            override fun targetsIn(period: Period) = targets[current].orEmpty()
        }
    private val follow = FollowNutrition(work, view)
    private val read = ReadNutrition(work, view) { _, reader, person -> reads += "$reader reads $person" }
    private val gym = TenantId.new()
    private val ana = ActorId.new()
    private val bea = ActorId.new()

    @Test
    fun `people see what was told about them, and it is noted`() {
        val monday = LocalDate.of(2026, 11, 30)
        val energy = Nutrients(mapOf(NutrientKey("energyKcal") to BigDecimal("2000")))
        val day = DiaryDay(monday, 1, 2, energy, emptySet())
        follow.day(gym, ana, day)
        follow.target(gym, ana, Target(monday, 1, energy))
        val period = Period(monday, monday)

        val seen = read.overview(RequestContext(gym, Actor.User(ana)), period)

        seen.days.map { it.day to it.goal } shouldContainExactly listOf(day to energy)
        read.overview(RequestContext(gym, Actor.User(bea)), period).days.size shouldBe 0
        read.overview(RequestContext(TenantId.new(), Actor.User(ana)), period).days.size shouldBe 0
        reads.first() shouldBe "${Actor.User(ana)} reads $ana"
        reads.size shouldBe 3
    }
}
