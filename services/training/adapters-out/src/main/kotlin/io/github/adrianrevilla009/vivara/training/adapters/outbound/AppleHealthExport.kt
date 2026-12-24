package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.training.application.UnreadableFile
import io.github.adrianrevilla009.vivara.training.domain.Figure
import io.github.adrianrevilla009.vivara.training.domain.FigureKind
import io.github.adrianrevilla009.vivara.training.domain.FoundWorkout
import io.github.adrianrevilla009.vivara.training.domain.HealthFile
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Measured
import io.github.adrianrevilla009.vivara.training.domain.Metres
import io.github.adrianrevilla009.vivara.training.domain.Seconds
import io.github.adrianrevilla009.vivara.training.domain.Source
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader
import kotlin.math.roundToInt

/**
 * The export that the Health app of an iPhone writes. It holds every single measurement, so it is summed up while it is
 * read. Days are those of the clock where the person was: each time has its offset.
 */
internal class AppleHealthExport {
    /** For each kind and day what each device said; a phone and a watch count the same steps. */
    private val sums = mutableMapOf<Pair<FigureKind, LocalDate>, MutableMap<String, Double>>()
    private var parts = 0
    private val latest = mutableMapOf<Pair<FigureKind, LocalDate>, Pair<OffsetDateTime, BigDecimal>>()
    private val workouts = mutableListOf<FoundWorkout>()

    fun read(xml: XMLStreamReader): HealthFile {
        while (xml.hasNext()) {
            if (xml.next() == XMLStreamConstants.START_ELEMENT) {
                when (xml.localName) {
                    "Record" -> measurement(xml)
                    "Workout" -> workout(xml)?.let(workouts::addFound)
                }
            }
        }
        val summed = sums.map { (at, devices) -> at to devices.values.max().toBigDecimal() }
        val figures =
            (summed + latest.map { (at, last) -> at to last.second }).mapNotNull { (at, value) ->
                val (kind, on) = at
                kind.value(value)?.let { Figure(on, kind, it, Source.APPLE_HEALTH) }
            }
        return HealthFile(Source.APPLE_HEALTH, workouts, figures)
    }

    private fun measurement(xml: XMLStreamReader) {
        when (xml.attribute("type")) {
            "HKQuantityTypeIdentifierStepCount" -> {
                add(xml, FigureKind.STEPS, xml.at("startDate"), xml.value())
            }

            "HKCategoryTypeIdentifierSleepAnalysis" -> {
                sleep(xml)
            }

            "HKQuantityTypeIdentifierRestingHeartRate" -> {
                keep(xml, FigureKind.RESTING_HEART_RATE, 1.0)
            }

            "HKQuantityTypeIdentifierBodyMass" -> {
                keep(xml, FigureKind.WEIGHT, KILOGRAMS[xml.attribute("unit")])
            }

            "HKQuantityTypeIdentifierBodyFatPercentage" -> {
                keep(xml, FigureKind.BODY_FAT, PERCENT)
            }

            "HKQuantityTypeIdentifierWaistCircumference" -> {
                keep(
                    xml,
                    FigureKind.WAIST,
                    CENTIMETRES[xml.attribute("unit")],
                )
            }
        }
    }

    /**
     * A night belongs to the day on which it ends. A watch writes it in many parts, so what ends in the evening belongs
     * to the next day already.
     */
    private fun sleep(xml: XMLStreamReader) {
        val isAsleep = xml.attribute("value").orEmpty().startsWith("HKCategoryValueSleepAnalysisAsleep")
        val end = xml.at("endDate")
        val start = xml.at("startDate")
        if (isAsleep && end != null && start != null) {
            add(xml, FigureKind.SLEEP, end + EVENING, Duration.between(start, end).toMinutes().toDouble())
        }
    }

    private fun add(
        xml: XMLStreamReader,
        kind: FigureKind,
        at: OffsetDateTime?,
        value: Double?,
    ) {
        if (at == null || value == null) return
        val devices = sums.getOrPut(kind to at.toLocalDate()) { mutableMapOf() }
        val device = xml.attribute("sourceName").orEmpty()
        if (device.length > LONGEST_NAME) throw UnreadableFile("Too long a name of a device")
        if (device !in devices) parts++
        checkAmount(parts)
        devices.merge(device, value, Double::plus)
    }

    /** The last one of a day counts. In a [unit] we do not know it is left out. */
    private fun keep(
        xml: XMLStreamReader,
        kind: FigureKind,
        unit: Double?,
    ) {
        val at = xml.at("startDate")
        val value = xml.value()
        if (at == null || value == null || unit == null) return
        latest.merge(kind to at.toLocalDate(), at to (value * unit).toBigDecimal()) { known, found ->
            if (found.first >= known.first) found else known
        }
        checkAmount(latest.size)
    }

    /** Reads up to the end of the element: newer versions keep the distance in elements inside. */
    private fun workout(xml: XMLStreamReader): FoundWorkout? {
        val start = xml.at("startDate")
        val end = xml.at("endDate")
        val title = titleOf(xml.attribute("workoutActivityType").orEmpty())
        var metres =
            xml.attribute("totalDistance")?.toDoubleOrNull()?.times(METRES[xml.attribute("totalDistanceUnit")] ?: 0.0)
        var kcal = xml.attribute("totalEnergyBurned")?.toDoubleOrNull()
        var heartRate: Double? = null
        while (xml.next() != XMLStreamConstants.END_ELEMENT || xml.localName != "Workout") {
            if (xml.isStartElement && xml.localName == "WorkoutStatistics") {
                val type = xml.attribute("type").orEmpty()
                val sum = xml.attribute("sum")?.toDoubleOrNull()
                when {
                    "Distance" in type -> metres = sum?.times(METRES[xml.attribute("unit")] ?: 0.0)
                    type.endsWith("ActiveEnergyBurned") -> kcal = sum
                    type.endsWith("HeartRate") -> heartRate = xml.attribute("average")?.toDoubleOrNull()
                }
            }
        }
        if (start == null || end == null) return null
        return FoundWorkout(
            start.toInstant(),
            start.toLocalDate(),
            title,
            secondsOf(Duration.between(start, end).seconds),
            measured(metres, kcal, heartRate),
        )
    }

    /** `HKWorkoutActivityTypeTraditionalStrengthTraining` is "Traditional strength training". */
    private fun titleOf(type: String): Label {
        val words = type.removePrefix("HKWorkoutActivityType").replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").lowercase()
        return Label.of(words.replaceFirstChar(Char::uppercase)) ?: WORKOUT
    }

    /** A person has some thousand days and a few devices. Only a file made to hurt has more than memory holds. */
    private fun checkAmount(days: Int) {
        if (days > MOST_DAYS) throw UnreadableFile("More days or devices than a person has")
    }

    private fun XMLStreamReader.value() = attribute("value")?.toDoubleOrNull()

    private fun XMLStreamReader.at(name: String) = attribute(name)?.let { OffsetDateTime.parse(it, TIME) }

    private companion object {
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z")
        val KILOGRAMS = mapOf("kg" to 1.0, "lb" to 0.45359237)
        val CENTIMETRES = mapOf("cm" to 1.0, "in" to 2.54, "m" to 100.0)
        val METRES = mapOf("km" to 1000.0, "mi" to 1609.344, "m" to 1.0)
        const val PERCENT = 100.0
        const val MOST_DAYS = 100_000
        const val LONGEST_NAME = 200

        /** From six in the evening. */
        val EVENING: Duration = Duration.ofHours(6)
    }
}

internal val WORKOUT = checkNotNull(Label.of("Workout"))

/** What a device says may be nonsense; then it is left out. */
internal fun secondsOf(seconds: Long): Seconds? = seconds.takeIf { it in 1..Seconds.MOST }?.let { Seconds(it.toInt()) }

internal fun measured(
    metres: Double?,
    kcal: Double?,
    heartRate: Double?,
) = Measured(
    metres?.takeIf { it >= 1 && it <= Metres.MOST }?.let { Metres(it.roundToInt()) },
    kcal?.takeIf { it >= 1 && it <= Measured.MOST_KCAL }?.roundToInt(),
    heartRate?.takeIf { it.roundToInt() in Measured.HEART_RATES }?.roundToInt(),
)
