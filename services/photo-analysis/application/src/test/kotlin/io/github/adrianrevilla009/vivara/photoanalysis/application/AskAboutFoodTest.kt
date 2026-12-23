package io.github.adrianrevilla009.vivara.photoanalysis.application

import io.github.adrianrevilla009.vivara.photoanalysis.domain.AnalysisId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Correction
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Eaten
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Failure
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodName
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Grams
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Language
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Plan
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Sentence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.State
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Verdict
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

class AskAboutFoodTest {
    private val kitchen = Kitchen()
    private val ask = kitchen.ask
    private val model = kitchen.model
    private val today = LocalDate.of(2026, 12, 31)
    private var keys = 0

    private fun photo(
        file: String = "a photo",
        key: String = "attempt-${keys++}",
        language: Language = Language.ENGLISH,
    ) = ask.photo(kitchen.ana, IdempotencyKey(key), file.toByteArray(), language)

    private fun say(
        words: String,
        after: AnalysisId? = null,
    ) = ask.sentence(
        kitchen.ana,
        IdempotencyKey("sentence-${keys++}"),
        Sentence.of(words)!!,
        Language.SPANISH,
        after,
    )

    private fun <T> Outcome<Refusal, T>.value() = shouldBeInstanceOf<Outcome.Success<T>>().value

    private fun stateOf(id: AnalysisId) = ask.find(kitchen.ana, id).value().state

    private fun wait(time: Duration) {
        kitchen.now += time
    }

    private fun eaten(
        candidate: Int?,
        name: String,
        grams: Int,
    ) = Eaten(candidate, FoodName.of(name)!!, Grams(grams), null)

    @Test
    fun `a photo waits, is read, and is gone`() {
        val id = photo().value()
        stateOf(id) shouldBe State.Waiting
        kitchen.used shouldBe mapOf(today to 1)

        kitchen.read.readDue() shouldBe 1

        ask.find(kitchen.ana, id).value().candidates shouldContainExactly listOf(Kitchen.EGG)
        kitchen.waiting.keys.shouldBeEmpty()
        kitchen.events shouldContainExactly listOf(YearMonth.of(2026, 12), id)
        kitchen.read.readDue() shouldBe 0
    }

    @Test
    fun `no photo, no consent or an old one, no analysis`() {
        photo("") shouldBe Outcome.failure(Refusal.NO_PHOTO)
        listOf(null, CONSENT_VERSION - 1).forEach {
            kitchen.consent = it
            photo() shouldBe Outcome.failure(Refusal.NO_CONSENT)
            say("two eggs") shouldBe Outcome.failure(Refusal.NO_CONSENT)
        }
        kitchen.rows.keys.shouldBeEmpty()
        kitchen.used shouldBe emptyMap()
        // Only the one with a consent.
        kitchen.opened shouldBe 1
    }

    @Test
    fun `an attempt that is repeated is one question`() {
        val id = photo(key = "attempt-x").value()

        photo(key = "attempt-x").value() shouldBe id
        model.name = "a model that came in between"
        photo(key = "attempt-x").value() shouldBe id
        photo("another", key = "attempt-x") shouldBe Outcome.failure(Refusal.KEY_REUSED)
        kitchen.used shouldBe mapOf(today to 1)
    }

    @Test
    fun `the same photo gets the same answer at once and does not count`() {
        photo().value()
        kitchen.read.readDue()

        photo().value() shouldBe kitchen.rows.keys.single()

        kitchen.waiting.keys.shouldBeEmpty()
        kitchen.used shouldBe mapOf(today to 1)
        stateOf(photo(language = Language.SPANISH).value()) shouldBe State.Waiting
        model.name = "better-model"
        stateOf(photo().value()) shouldBe State.Waiting
    }

    @Test
    fun `the last one of the day and of the month can be asked, not one more`() {
        kitchen.used[today] = 29
        photo("1").value()
        photo("2") shouldBe Outcome.failure(Refusal.SPENT_TODAY)

        wait(Duration.ofHours(1))
        kitchen.usedByOthers = 69
        photo("3").value()
        photo("4") shouldBe Outcome.failure(Refusal.SPENT_THIS_MONTH)
        ask.allowance(kitchen.ana).run { leftToday to leftThisMonth } shouldBe (29 to 0)

        kitchen.follow.plan(kitchen.gym, Plan.GROWTH, kitchen.now)
        ask.allowance(kitchen.ana).leftThisMonth shouldBe 1_900
        photo("4").value()
    }

    @Test
    fun `a sentence corrects an answer`() {
        val first = photo().value()
        say("it was bread", first) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        kitchen.read.readDue()
        model.script = listOf({ listOf(Kitchen.BREAD) })

        val second = say("it was bread", first).value()
        kitchen.read.readDue()

        model.asked.last() shouldBe
            Question.OfSentence(Sentence.of("it was bread")!!, listOf(Kitchen.EGG), Language.SPANISH)
        ask.find(kitchen.ana, second).value().candidates shouldContainExactly listOf(Kitchen.BREAD)
        stateOf(say("it was bread").value()) shouldBe State.Waiting
        say("eggs", AnalysisId(UUID.randomUUID())) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `the first verdict counts`() {
        val id = photo().value()
        val turkey = Verdict(listOf(eaten(0, "Turkey", 100)), kitchen.now)
        ask.judge(kitchen.ana, id, turkey) shouldBe Outcome.failure(Refusal.NOT_READ)
        kitchen.read.readDue()

        ask.judge(kitchen.ana, id, Verdict(listOf(eaten(1, "Egg", 1)), kitchen.now)) shouldBe
            Outcome.failure(Refusal.WRONG_CANDIDATE)
        repeat(2) { ask.judge(kitchen.ana, id, turkey) shouldBe Outcome.success(Unit) }
        ask.judge(kitchen.ana, id, Verdict(emptyList(), kitchen.now)) shouldBe Outcome.success(Unit)

        kitchen.rows.getValue(id).verdict shouldBe turkey
        kitchen.events.filterIsInstance<Correction>() shouldContainExactly listOf(Correction(0, 1, 0, 0, 40))
        ask.judge(kitchen.ana, AnalysisId(UUID.randomUUID()), turkey) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `a model that stumbles is asked three times, then the question is given back`() {
        model.script = listOf({ throw ModelFailure("busy") })
        val id = photo().value()

        kitchen.read.readDue()
        kitchen.read.readDue() shouldBe 0
        wait(ReadFood.PAUSE)
        kitchen.read.readDue() shouldBe 1
        wait(ReadFood.PAUSE)
        kitchen.read.readDue() shouldBe 0
        wait(ReadFood.PAUSE)
        stateOf(id) shouldBe State.Waiting
        kitchen.read.readDue() shouldBe 1

        stateOf(id) shouldBe State.Failed(Failure.NO_ANSWER, kitchen.now)
        model.asked.size shouldBe 3
        kitchen.used shouldBe mapOf(today to 0)
        kitchen.waiting.keys.shouldBeEmpty()
    }

    @Test
    fun `an answer that is no use is paid and counts, or it could be asked for without end`() {
        model.price = Micros(10)
        model.script = listOf({ throw ModelFailure("no list", wasAnswered = true, cost = Micros(4)) })
        val id = photo().value()

        repeat(ReadFood.ATTEMPTS) {
            kitchen.read.readDue()
            wait(ReadFood.PAUSE.multipliedBy(3))
        }

        stateOf(id).shouldBeInstanceOf<State.Failed>().why shouldBe Failure.NO_ANSWER
        kitchen.spent shouldBe Micros(12)
        kitchen.used shouldBe mapOf(today to 1)
    }

    @Test
    fun `a refusal of the model is final`() {
        model.script = listOf({ throw ModelFailure("no", isTemporary = false) })
        val id = photo().value()

        kitchen.read.readDue()

        stateOf(id) shouldBe State.Failed(Failure.NO_ANSWER, kitchen.now)
        model.asked.size shouldBe 1
    }

    @Test
    fun `work that was lost with its worker is done again, not forever`() {
        val id = photo().value()
        kitchen.waiting.getValue(id).attempts = ReadFood.ATTEMPTS

        kitchen.read.readDue()

        stateOf(id) shouldBe State.Failed(Failure.NO_ANSWER, kitchen.now)
        model.asked.shouldBeEmpty()
    }

    @Test
    fun `nothing is asked that the month's money does not cover`() {
        model.price = Micros(400_000)
        model.cost = Micros(300_000)
        kitchen.most = Micros(1_000_000)
        val ids = (1..4).map { photo("$it").value() }

        kitchen.read.readDue() shouldBe 4

        ids.map(::stateOf).map { it is State.Read } shouldContainExactly listOf(true, true, true, false)
        stateOf(ids.last()) shouldBe State.Failed(Failure.BUDGET, kitchen.now)
        kitchen.spent shouldBe Micros(900_000)
        kitchen.used shouldBe mapOf(today to 3)
    }

    @Test
    fun `without a budget a model that costs money is never asked, a free one is`() {
        kitchen.most = Micros.NOTHING
        model.price = Micros(1)
        val paid = photo("1").value()
        kitchen.read.readDue()
        stateOf(paid) shouldBe State.Failed(Failure.BUDGET, kitchen.now)

        model.price = Micros.NOTHING
        val free = photo("2").value()
        kitchen.read.readDue()
        stateOf(free).shouldBeInstanceOf<State.Read>()
    }

    @Test
    fun `an answer to something that was taken back is paid and forgotten`() {
        model.cost = Micros(7)
        model.script =
            listOf({
                ask.remove(kitchen.ana, kitchen.rows.keys.single())
                listOf(Kitchen.EGG)
            })
        val id = photo().value()

        kitchen.read.readDue()

        ask.find(kitchen.ana, id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        kitchen.spent shouldBe Micros(7)
        kitchen.events shouldContainExactly listOf(YearMonth.of(2026, 12))
    }

    @Test
    fun `a question taken back before its turn is not asked`() {
        val id = photo().value()
        ask.remove(kitchen.ana, id)

        kitchen.read.readDue() shouldBe 0
        ask.remove(kitchen.ana, id)
        model.asked.shouldBeEmpty()
    }

    @Test
    fun `who takes the consent back takes everything along`() {
        photo().value()
        val person = kitchen.ana.person
        kitchen.follow.consent(person, null, Instant.ofEpochMilli(5))
        kitchen.rows.keys.shouldBeEmpty()

        kitchen.follow.consent(person, 1, Instant.ofEpochMilli(6))
        val id = photo().value()
        kitchen.follow.consent(person, null, Instant.ofEpochMilli(5))
        kitchen.rows[id] shouldNotBe null
        kitchen.follow.consent(person, 1, kitchen.now + Duration.ofHours(2))
        kitchen.rows[id] shouldNotBe null

        // An old no that arrives after a newer yes.
        kitchen.follow.consent(person, null, kitchen.now + Duration.ofHours(1))
        kitchen.rows.keys.shouldBeEmpty()
        kitchen.consent shouldBe 1
    }

    @Test
    fun `old analyses go`() {
        photo().value()
        kitchen.read.forgetOld() shouldBe 0
        wait(Duration.ofDays(91))
        kitchen.read.forgetOld() shouldBe 1
    }
}
