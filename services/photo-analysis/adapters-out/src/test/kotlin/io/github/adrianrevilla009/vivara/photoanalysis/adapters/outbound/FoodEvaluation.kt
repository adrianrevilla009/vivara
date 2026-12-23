package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.ModelFailure
import io.github.adrianrevilla009.vivara.photoanalysis.application.Question
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Confidence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodName
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Grams
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Language
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Sentence
import tools.jackson.module.kotlin.readValue
import java.io.File
import java.net.URI
import java.time.Duration
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DATASET = "https://storage.googleapis.com/nutrition5k_dataset/nutrition5k_dataset"

/** Oil and salt are on the scales but not in the picture. */
private const val VISIBLE_GRAMS = 10.0

private data class Food(
    val names: List<String> = emptyList(),
    val name: String = "",
    val grams: Double,
)

private data class Case(
    val language: String,
    val words: String,
    val before: List<Food>?,
    val eaten: List<Food>,
)

private class Answered(
    val what: String,
    val plate: List<Truth>,
    val weight: Double,
    val reading: Reading?,
) {
    val score = Scores.compare(reading?.candidates.orEmpty(), plate)
    val offBy = abs(score.gramsGuessed - weight) / weight.coerceAtLeast(1.0)
}

/**
 * Asks a model about the evaluation set with the prompts and the code of the service, and writes a report.
 * Arguments: the URL of an Ollama server, the name of the model, the folder of the set, the report.
 */
fun main(args: Array<String>) {
    val (url, name, set) = args
    val model = OllamaModel(url, name, Duration.ofMinutes(10))

    fun ask(question: Question): Reading? =
        try {
            model.read(question)
        } catch (failure: ModelFailure) {
            println("  no answer: ${failure.message}")
            null
        }
    val dishes = photosOf(File(set, "dishes.txt").readLines().filter { it.isNotBlank() }, ::ask)
    val sentences = sentencesOf(JSON.readValue<List<Case>>(File(set, "sentences.json")), ::ask)
    File(args.last()).writeText(Report(name, Prompts(), dishes, sentences).text())
}

private fun photosOf(
    dishes: List<String>,
    ask: (Question) -> Reading?,
): List<Answered> {
    val facts =
        URI("$DATASET/metadata/dish_metadata_cafe1.csv")
            .toURL()
            .readText()
            .lines()
            .map { it.split(",") }
            .associateBy { it.first() }
    return dishes.map { dish ->
        val row = facts.getValue(dish)
        // Id, energy, weight, fat, carbohydrate and protein, then for each ingredient id, name, weight and facts.
        val plate =
            row
                .drop(6)
                .chunked(7)
                .filter { it.size == 7 }
                .map { Truth(listOf(it[1]), it[2].toDouble()) }
        val file = URI("$DATASET/imagery/realsense_overhead/$dish/rgb.png").toURL().readBytes()
        val photo = checkNotNull(PhotoFiles().prepare(file)) { "$dish has no photo" }
        val visible = plate.filter { it.grams >= VISIBLE_GRAMS }
        Answered(dish, visible, row[2].toDouble(), ask(Question.OfPhoto(photo, Language.ENGLISH))).also(::show)
    }
}

private fun sentencesOf(
    cases: List<Case>,
    ask: (Question) -> Reading?,
): List<Answered> =
    cases.map { case ->
        val before =
            case.before.orEmpty().map {
                Candidate(checkNotNull(FoodName.of(it.name)), Grams(it.grams.roundToInt()), Confidence(80))
            }
        val language = checkNotNull(Language.of(case.language))
        val question = Question.OfSentence(checkNotNull(Sentence.of(case.words)), before, language)
        val plate = case.eaten.map { Truth(it.names, it.grams) }
        val what =
            if (before.isEmpty()) {
                case.words
            } else {
                "${case.words} (after ${before.joinToString {
                    it.name.value
                }})"
            }
        Answered(what, plate, plate.sumOf { it.grams }, ask(question)).also(::show)
    }

private fun show(answered: Answered) {
    val seen = answered.reading?.candidates?.joinToString { "${it.name} ${it.grams.value} g" }
    println(
        "${answered.what}: $seen (truth: ${answered.plate.joinToString {
            "${it.names.first()} ${it.grams.roundToInt()} g"
        }})",
    )
}

private class Report(
    private val model: String,
    private val prompts: Prompts,
    private val dishes: List<Answered>,
    private val sentences: List<Answered>,
) {
    fun text(): String {
        val seen = dishes.sumOf { it.score.gramsSeen }
        val middle = median(dishes.map { it.weight })
        val named = dishes.sumOf { it.score.fits.size }
        val foods = sentences.sumOf { it.plate.size }
        val rows =
            listOf(
                "Model" to "`$model`, prompts `${prompts.names.joinToString("`, `")}`",
                "Photos" to "${dishes.size}, ${dishes.count { it.reading == null }} without an answer",
                "Weight of the visible foods that was recognised" to
                    share(seen, seen + dishes.sumOf { it.score.gramsMissed }),
                "Foods named that are on the plate" to share(dishes.sumOf { it.score.named }, named),
                "Weight of the meal off by, median" to percent(median(dishes.map { it.offBy })),
                "The same if every meal was said to weigh ${middle.roundToInt()} g" to
                    percent(median(dishes.map { abs(middle - it.weight) / it.weight })),
                "Seconds for a photo, median and longest" to seconds(dishes),
                "Tokens for a photo, in and out" to tokens(dishes),
                "Sentences" to "${sentences.size}, ${sentences.count { it.reading == null }} without an answer",
                "Foods that were said and found" to share(foods - sentences.sumOf { it.score.missed.size }, foods),
                "Weights within 30%" to share(sentences.sumOf { it.score.weighedWithin(CLOSE) }, foods),
                "Sentences with exactly the right foods" to
                    share(sentences.count { it.score.isComplete }, sentences.size),
                "Seconds for a sentence, median and longest" to seconds(sentences),
                "Tokens for a sentence, in and out" to tokens(sentences),
            )
        return "| Measure | Result |\n| --- | --- |\n" +
            rows.joinToString("") { (name, value) -> "| $name | $value |\n" }
    }

    private fun median(values: List<Double>): Double =
        values.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }

    private fun percent(share: Double) = "${(share * 100).roundToInt()}%"

    private fun share(
        part: Number,
        whole: Number,
    ) = percent(part.toDouble() / whole.toDouble().coerceAtLeast(1.0))

    private fun seconds(answers: List<Answered>): String {
        val times = answers.mapNotNull { it.reading?.effort?.millis }.map { it / 1000.0 }.ifEmpty { listOf(0.0) }
        return "${median(times).roundToInt()} and ${times.max().roundToInt()}"
    }

    private fun tokens(answers: List<Answered>): String {
        val efforts = answers.mapNotNull { it.reading?.effort }
        val count = efforts.size.coerceAtLeast(1)
        return "${efforts.sumOf { it.tokensIn } / count} and ${efforts.sumOf { it.tokensOut } / count}"
    }

    private companion object {
        const val CLOSE = 0.3
    }
}
