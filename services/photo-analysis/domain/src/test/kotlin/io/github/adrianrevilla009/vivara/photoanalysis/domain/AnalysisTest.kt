package io.github.adrianrevilla009.vivara.photoanalysis.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class AnalysisTest {
    private val now = Instant.parse("2026-12-01T10:00:00Z")

    private fun candidate(
        name: String,
        grams: Int,
    ) = Candidate(FoodName.of(name)!!, Grams(grams), Confidence(80))

    private fun eaten(
        candidate: Int?,
        name: String,
        grams: Int,
    ) = Eaten(candidate, FoodName.of(name)!!, Grams(grams), null)

    @Test
    fun `names are short and plain`() {
        FoodName.of("  Boiled \n egg ")?.value shouldBe "Boiled egg"
        FoodName.of("x".repeat(100))?.value?.length shouldBe 100
        listOf("", "  ", "x".repeat(101), "a\u0000b").map(FoodName::of) shouldBe List(4) { null }
    }

    @Test
    fun `a helping weighs something, and not a ton`() {
        listOf(null, 0, 1, 5_000, 5_001).map { Grams.of(it)?.value } shouldBe listOf(null, null, 1, 5_000, null)
        shouldThrow<IllegalArgumentException> { Grams(0) }
        shouldThrow<IllegalArgumentException> { Confidence(101) }
        shouldThrow<IllegalArgumentException> { Micros(-1) }
    }

    @Test
    fun `the limits themselves are allowed, and costs add up`() {
        listOf(0, 100).map { Confidence(it).percent } shouldBe listOf(0, 100)
        shouldThrow<IllegalArgumentException> { Confidence(-1) }
        (Micros.NOTHING + Micros(3) + Micros(4)).value shouldBe 7
        Reading("model", "food-photo/v1", List(12) { candidate("Egg", 60) }, Effort(5, 1, 2, Micros(3)))
            .candidates.size shouldBe 12
        Verdict(List(24) { eaten(null, "Rice", 1) }, now).eaten.size shouldBe 24
    }

    @Test
    fun `a sentence has a few words and may have lines`() {
        Sentence.of(" two eggs\nand bread ")?.value shouldBe "two eggs\nand bread"
        Sentence.of("x".repeat(500))?.value?.length shouldBe 500
        listOf("x", " x ", "x".repeat(501), "egg\u0007").map(Sentence::of) shouldBe List(4) { null }
    }

    @Test
    fun `only the languages of the catalog are known`() {
        listOf("es", "en", "fr", null).map(Language::of) shouldBe listOf(Language.SPANISH, Language.ENGLISH, null, null)
    }

    @Test
    fun `only an analysis that was read has candidates`() {
        val egg = candidate("Egg", 60)
        val effort = Effort(5, 1, 2, Micros(3))
        val reading = Reading("model", "food-photo/v1", listOf(egg), effort)
        val asked =
            Analysis(AnalysisId(UUID.randomUUID()), person, Kind.PHOTO, Language.ENGLISH, null, null, "f", now)

        asked.candidates shouldBe emptyList()
        asked.copy(state = State.Failed(Failure.NO_ANSWER, now)).candidates shouldBe emptyList()
        asked.copy(state = State.Read(reading, now)).candidates shouldBe listOf(egg)
        shouldThrow<IllegalArgumentException> { reading.copy(candidates = List(13) { egg }) }
    }

    @Test
    fun `a verdict is compared with the candidates`() {
        val candidates = listOf(candidate("Rice", 200), candidate("Chicken", 150), candidate("Bread", 40))
        val verdict =
            Verdict(listOf(eaten(0, "Rice", 200), eaten(1, "Turkey", 120), eaten(null, "Oil", 10)), now)

        verdict.comparedTo(candidates) shouldBe Correction(right = 1, changed = 1, wrong = 1, missed = 1, gramsOff = 30)
        Verdict(listOf(eaten(0, "Rice", 250)), now).comparedTo(candidates) shouldBe Correction(0, 1, 2, 0, 50)
        Verdict(emptyList(), now).comparedTo(candidates) shouldBe Correction(0, 0, 3, 0, 0)
    }

    @Test
    fun `a verdict cannot name what was not there, nor the same twice`() {
        Verdict(listOf(eaten(1, "Rice", 1)), now).comparedTo(listOf(candidate("Rice", 1))) shouldBe null
        Verdict(listOf(eaten(-1, "Rice", 1)), now).comparedTo(listOf(candidate("Rice", 1))) shouldBe null
        shouldThrow<IllegalArgumentException> { Verdict(List(2) { eaten(0, "Rice", 1) }, now) }
        shouldThrow<IllegalArgumentException> { Verdict(List(25) { eaten(null, "Rice", 1) }, now) }
    }

    @Test
    fun `the smaller allowance counts, and nobody owes any`() {
        fun left(
            today: Int,
            month: Int,
        ) = Allowance(Plan.STARTER, Usage(today, month)).run { Triple(leftToday, leftThisMonth, isSpent) }

        left(0, 0) shouldBe Triple(30, 100, false)
        left(29, 99) shouldBe Triple(1, 1, false)
        left(30, 40) shouldBe Triple(0, 60, true)
        left(1, 100) shouldBe Triple(29, 0, true)
        left(31, 101) shouldBe Triple(0, 0, true)
    }

    private companion object {
        val person = ActorId.new()
    }
}
