package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class RunAccountTest {
    private val desk = Desk()
    private var messages = 0

    private fun tell(
        subject: Subject,
        about: String,
    ) = desk.news.take(Message("evt_${messages++}", subject, about, null))

    private fun inForce() = desk.plansInForce.map { it.inForce }

    private fun choose(plan: Plan) = desk.payouts.choose(desk.owner, desk.key(), plan)

    @Test
    fun `only those who run the money see and change the account and the plan`() {
        val refused = Outcome.failure(Refusal.NOT_ALLOWED)
        val ana = desk.person(setOf(CREDITS_MANAGE))
        desk.payouts.account(ana) shouldBe refused
        desk.payouts.onboard(ana) shouldBe refused
        desk.payouts.plan(ana) shouldBe refused
        desk.payouts.choose(ana, desk.key(), Plan.GROWTH) shouldBe refused
        desk.payouts.end(ana) shouldBe refused
    }

    @Test
    fun `an account is opened once`() {
        desk.payouts.account(desk.owner) shouldBe Outcome.success(null)
        desk.provider.isAway = true
        desk.payouts.onboard(desk.owner) shouldBe Outcome.failure(Refusal.PROVIDER_AWAY)
        desk.provider.isAway = false
        repeat(2) { desk.payouts.onboard(desk.owner) }
        desk.provider.opened shouldBe 1
        desk.payouts.account(desk.owner).map { it?.takesMoney } shouldBe Outcome.success(false)
        desk.trail shouldContainExactly listOf("account.opened")
    }

    @Test
    fun `a plan is in force once the provider says so`() {
        choose(Plan.STARTER) shouldBe Outcome.failure(Refusal.SAME_PLAN)
        choose(Plan.GROWTH).map { it != null } shouldBe Outcome.success(true)
        desk.plan shouldBe null
        val ref = desk.provider.plan(desk.tenant, Plan.GROWTH)
        repeat(2) { tell(Subject.SUBSCRIPTION, ref.value) }
        inForce() shouldContainExactly listOf(Plan.GROWTH)
        choose(Plan.GROWTH) shouldBe Outcome.failure(Refusal.SAME_PLAN)
    }

    @Test
    fun `a running plan is switched at once and ends with its period`() {
        val ref = desk.provider.plan(desk.tenant, Plan.GROWTH)
        tell(Subject.SUBSCRIPTION, ref.value)
        choose(Plan.UNLIMITED) shouldBe Outcome.success(null)
        inForce() shouldContainExactly listOf(Plan.GROWTH, Plan.UNLIMITED)
        desk.payouts.end(desk.owner) shouldBe Outcome.success(Unit)
        desk.plan?.subscription?.ending shouldBe true
        inForce().last() shouldBe Plan.UNLIMITED
        desk.provider.change(ref) { copy(status = SubscriptionStatus.ENDED) }
        tell(Subject.SUBSCRIPTION, ref.value)
        inForce().last() shouldBe Plan.STARTER
        desk.payouts.end(desk.owner) shouldBe Outcome.failure(Refusal.SAME_PLAN)
        choose(Plan.GROWTH)
        desk.provider.trials shouldContainExactly listOf(false)
    }

    @Test
    fun `a late payment keeps the plan, and news of an old subscription does not end the new one`() {
        val old = desk.provider.plan(desk.tenant, Plan.GROWTH, "sub_old")
        tell(Subject.SUBSCRIPTION, old.value)
        desk.provider.change(old) { copy(status = SubscriptionStatus.PAST_DUE) }
        tell(Subject.SUBSCRIPTION, old.value)
        inForce().last() shouldBe Plan.GROWTH
        desk.provider.change(old) { copy(status = SubscriptionStatus.ENDED) }
        tell(Subject.SUBSCRIPTION, old.value)
        inForce().last() shouldBe Plan.STARTER
        val new = desk.provider.plan(desk.tenant, Plan.UNLIMITED, "sub_new")
        val invoice = desk.provider.invoice("in_1", Money(14_900), null, new)
        tell(Subject.INVOICE, invoice.value)
        tell(Subject.SUBSCRIPTION, old.value)
        inForce().last() shouldBe Plan.UNLIMITED
        desk.payouts.plan(desk.owner).map { it.invoices.size } shouldBe Outcome.success(1)
        tell(Subject.CHECKOUT, "cs_1")
    }

    @Test
    fun `of two plans that were paid at the same time only the first one goes on`() {
        val first = desk.provider.plan(desk.tenant, Plan.GROWTH, "sub_first")
        val second = desk.provider.plan(desk.tenant, Plan.UNLIMITED, "sub_second")
        listOf(first, second, second).forEach { tell(Subject.SUBSCRIPTION, it.value) }
        desk.provider.stopped shouldContainExactly listOf(second)
        desk.plan?.subscription?.ref shouldBe first
        inForce() shouldContainExactly listOf(Plan.GROWTH)
    }
}
