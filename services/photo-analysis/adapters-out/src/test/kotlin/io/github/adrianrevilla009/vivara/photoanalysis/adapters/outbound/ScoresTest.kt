package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Confidence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodName
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Grams
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** The accuracy report is worth as much as its arithmetic. */
class ScoresTest {
    private fun guess(
        name: String,
        grams: Int,
    ) = Candidate(FoodName.of(name)!!, Grams(grams), Confidence(50))

    private fun truth(
        name: String,
        grams: Double,
    ) = Truth(listOf(name), grams)

    @Test
    fun `an answer is compared with the plate`() {
        val plate = listOf(truth("chicken", 150.0), truth("brown rice", 100.0), truth("olive oil", 5.0))
        val score =
            Scores.compare(
                listOf(guess("Grilled chicken", 180), guess("White bread", 40), guess("Rice", 50)),
                plate,
            )

        score.named shouldBe 2
        score.seen shouldBe plate.take(2)
        score.missed shouldBe plate.takeLast(1)
        score.gramsGuessed shouldBe 270
        score.weighedWithin(0.2) shouldBe plate.take(1)
        score.isComplete shouldBe false
    }

    @Test
    fun `names fit by what the food is`() {
        fun fits(
            guess: String,
            truth: String,
        ) = Scores.compare(listOf(guess(guess, 1)), listOf(truth(truth, 1.0))).isComplete

        fits("Tomatoes", "tomato") shouldBe true
        fits("Huevos cocidos", "huevo") shouldBe true
        fits("Café con leche", "cafe") shouldBe true
        fits("Berries", "berry") shouldBe true
        fits("Mixed greens", "lettuce") shouldBe true
        fits("Cookie", "cookies") shouldBe true
        fits("Blueberries", "berries") shouldBe true
        fits("Fish", "salmon") shouldBe true
        fits("Tuna", "salmon") shouldBe false
        fits("White rice", "egg whites") shouldBe false
        fits("Grilled vegetables", "grilled chicken") shouldBe false
    }

    @Test
    fun `one name for several foods is right for all of them`() {
        val plate = listOf(truth("arugula", 20.0), truth("lettuce", 30.0))

        Scores.compare(listOf(guess("Salad", 50)), plate).run {
            missed shouldBe emptyList()
            weighedWithin(0.1) shouldBe plate
            isComplete shouldBe false
        }
    }

    @Test
    fun `the same food twice is not complete`() {
        val plate = listOf(truth("rice", 100.0))

        Scores.compare(listOf(guess("Rice", 50), guess("White rice", 50)), plate).run {
            isComplete shouldBe false
            weighedWithin(0.6) shouldBe plate
        }
        Scores.compare(emptyList(), emptyList()).isComplete shouldBe true
    }
}
