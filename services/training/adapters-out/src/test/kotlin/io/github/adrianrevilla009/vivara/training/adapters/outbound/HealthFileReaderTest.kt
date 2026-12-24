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
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class HealthFileReaderTest {
    private val madrid = ZoneId.of("Europe/Madrid")
    private val monday = LocalDate.parse("2027-01-11")

    private fun read(content: ByteArray): HealthFile = HealthFileReader().read(content.inputStream(), madrid)

    private fun read(content: String) = read(content.toByteArray())

    private fun label(text: String) = checkNotNull(Label.of(text))

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
            }
        }
        return bytes.toByteArray()
    }

    private fun health(content: String) =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE HealthData [
        <!ELEMENT HealthData (ExportDate,Me,(Record|Workout)*)>
        ]>
        <HealthData locale="es_ES">
         <ExportDate value="2027-01-12 08:00:00 +0100"/>
         $content
        </HealthData>
        """.trimIndent()

    @Suppress("LongParameterList") // the attributes of a record
    private fun record(
        type: String,
        value: String,
        unit: String = "count",
        start: String = "2027-01-11 10:00:00 +0100",
        end: String = start,
        source: String = "Reloj",
    ) = """
        <Record type="HK$type" sourceName="$source" unit="$unit" startDate="$start" endDate="$end" value="$value">
         <MetadataEntry key="x" value="1"/>
        </Record>
        """

    private fun figures(vararg records: String) = read(health(records.joinToString("\n"))).figures

    private fun figure(
        kind: FigureKind,
        value: String,
        on: LocalDate = monday,
    ) = Figure(on, kind, value.toBigDecimal(), Source.APPLE_HEALTH)

    @Test
    fun `steps of a day are counted once, though the phone and the watch both count`() {
        val steps = "QuantityTypeIdentifierStepCount"
        figures(
            record(steps, "3000", source = "iPhone"),
            record(steps, "2500"),
            record(steps, "2000", start = "2027-01-11 23:59:00 +0100"),
            // In UTC this is still Monday; where the person was it is not.
            record(steps, "100", start = "2027-01-12 00:30:00 +0100"),
        ) shouldContainExactlyInAnyOrder
            listOf(figure(FigureKind.STEPS, "4500"), figure(FigureKind.STEPS, "100", monday.plusDays(1)))
    }

    @Test
    fun `a night belongs to the day it ends on, without being awake`() {
        val type = "CategoryTypeIdentifierSleepAnalysis"
        val value = "HKCategoryValueSleepAnalysis"
        figures(
            record(type, "${value}InBed", "", "2027-01-10 22:30:00 +0100", "2027-01-11 07:00:00 +0100"),
            record(type, "${value}AsleepCore", "", "2027-01-10 23:00:00 +0100", "2027-01-11 02:00:00 +0100"),
            record(type, "${value}Awake", "", "2027-01-11 02:00:00 +0100", "2027-01-11 02:10:00 +0100"),
            record(type, "${value}AsleepREM", "", "2027-01-11 02:10:00 +0100", "2027-01-11 06:40:00 +0100"),
        ) shouldContainExactly listOf(figure(FigureKind.SLEEP, "450"))
    }

    @Test
    fun `what somebody slept before midnight belongs to the same night`() {
        val type = "CategoryTypeIdentifierSleepAnalysis"
        val asleep = "HKCategoryValueSleepAnalysisAsleepCore"
        figures(
            record(type, asleep, "", "2027-01-10 22:30:00 +0100", "2027-01-10 23:10:00 +0100"),
            record(type, asleep, "", "2027-01-10 23:20:00 +0100", "2027-01-11 06:20:00 +0100"),
            // A nap.
            record(type, asleep, "", "2027-01-11 15:00:00 +0100", "2027-01-11 15:30:00 +0100"),
        ) shouldContainExactly listOf(figure(FigureKind.SLEEP, "490"))
    }

    @Test
    fun `of body measures the last of a day counts, in our units`() {
        val mass = "QuantityTypeIdentifierBodyMass"
        figures(
            record(mass, "180", "lb", "2027-01-11 20:00:00 +0100"),
            record(mass, "83", "kg"),
            record("QuantityTypeIdentifierBodyFatPercentage", "0.213", "%"),
            record("QuantityTypeIdentifierWaistCircumference", "33.5", "in"),
            record("QuantityTypeIdentifierRestingHeartRate", "57", "count/min"),
            // Left out: a unit nobody knows, a figure no body has, and what we do not keep.
            record(mass, "13", "st", "2027-01-11 21:00:00 +0100"),
            record("QuantityTypeIdentifierRestingHeartRate", "900", "count/min", "2027-01-10 21:00:00 +0100"),
            record("QuantityTypeIdentifierBloodGlucose", "90", "mg/dL"),
        ) shouldContainExactlyInAnyOrder
            listOf(
                figure(FigureKind.WEIGHT, "81.65"),
                figure(FigureKind.BODY_FAT, "21.3"),
                figure(FigureKind.WAIST, "85.1"),
                figure(FigureKind.RESTING_HEART_RATE, "57"),
            )
    }

    private val workouts =
        """
        <Workout workoutActivityType="HKWorkoutActivityTypeRunning" duration="30" durationUnit="min"
          startDate="2027-01-11 07:00:00 +0100" endDate="2027-01-11 07:30:00 +0100">
         <WorkoutStatistics type="HKQuantityTypeIdentifierHeartRate" average="151.6" unit="count/min"/>
         <WorkoutStatistics type="HKQuantityTypeIdentifierDistanceWalkingRunning" sum="5.21" unit="km"/>
         <WorkoutStatistics type="HKQuantityTypeIdentifierActiveEnergyBurned" sum="312.4" unit="kcal"/>
        </Workout>
        <Workout workoutActivityType="HKWorkoutActivityTypeTraditionalStrengthTraining" totalDistance="0"
          totalDistanceUnit="km" totalEnergyBurned="200" startDate="2027-01-11 18:00:00 +0100"
          endDate="2027-01-11 18:45:30 +0100"/>
        """

    @Test
    fun `workouts are read from the zip that the phone makes, in old and new forms`() {
        val zip =
            zipOf(
                "apple_health_export/workout-routes/route.gpx" to "<gpx/>",
                "apple_health_export/export_cda.xml" to "<ClinicalDocument/>",
                "apple_health_export/exportación.xml" to health(workouts),
            )
        val found = read(zip)

        found.source shouldBe Source.APPLE_HEALTH
        found.workouts shouldContainExactly
            listOf(
                FoundWorkout(
                    Instant.parse("2027-01-11T06:00:00Z"),
                    monday,
                    label("Running"),
                    Seconds(1_800),
                    Measured(Metres(5_210), 312, 152),
                ),
                FoundWorkout(
                    Instant.parse("2027-01-11T17:00:00Z"),
                    monday,
                    label("Traditional strength training"),
                    Seconds(2_730),
                    Measured(null, 200, null),
                ),
            )
    }

    private fun point(
        latitude: Double,
        time: String,
        heartRate: Int = 140,
    ) = """
        <trkpt lat="$latitude" lon="-3.7"><ele>650</ele><time>$time</time><extensions>
          <gpxtpx:TrackPointExtension><gpxtpx:hr>$heartRate</gpxtpx:hr></gpxtpx:TrackPointExtension>
        </extensions></trkpt>
        """

    private fun gpx(track: String) =
        """
        <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"
          xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1">
          <metadata><name>Not this</name><time>2020-01-01T00:00:00Z</time></metadata>
          $track
        </gpx>
        """

    @Test
    fun `a track becomes a workout with its length, without the way across a pause`() {
        // A hundredth of a degree to the north is 1112 metres.
        val parts =
            """
            <trk><name>Casa de Campo</name>
            <trkseg>${point(40.41, "2027-01-10T23:30:00Z", 120)}${point(40.42, "2027-01-10T23:36:00Z", 160)}</trkseg>
            <trkseg>${point(40.50, "2027-01-10T23:40:00Z")}${point(40.51, "2027-01-10T23:46:00Z")}</trkseg>
            </trk>
            """
        val run = read(gpx(parts)).workouts.single()

        listOf(run.title, run.on, run.startedAt, run.time) shouldBe
            listOf(label("Casa de Campo"), monday, Instant.parse("2027-01-10T23:30:00Z"), Seconds(960))
        checkNotNull(run.measured.distance).value shouldBeInRange 2_220..2_228
        run.measured.averageHeartRate shouldBe 140
    }

    /** A file as a watch writes it: a header, definitions and data. */
    private class Fit(
        private val order: ByteOrder,
    ) {
        private val out = ByteArrayOutputStream()

        fun define(
            type: Int,
            message: Int,
            fields: List<Pair<Int, Int>>,
            others: List<Int> = emptyList(),
        ) = apply {
            out.write(if (others.isEmpty()) 0x40 or type else 0x60 or type)
            out.write(byteArrayOf(0, if (order == ByteOrder.BIG_ENDIAN) 1 else 0))
            out.write(number(message.toLong(), 2))
            out.write(fields.size)
            fields.forEach { (number, size) -> out.write(byteArrayOf(number.toByte(), size.toByte(), 0)) }
            if (others.isNotEmpty()) {
                out.write(others.size)
                others.forEach { out.write(byteArrayOf(0, it.toByte(), 0)) }
            }
        }

        fun data(
            head: Int,
            vararg values: Pair<Long, Int>,
        ) = apply {
            out.write(head)
            values.forEach { (value, size) -> out.write(number(value, size)) }
        }

        private fun number(
            value: Long,
            size: Int,
        ): ByteArray {
            val little = ByteArray(size) { (value shr it * 8).toByte() }
            return if (order == ByteOrder.LITTLE_ENDIAN) little else little.reversedArray()
        }

        fun file(length: Int = out.size()): ByteArray {
            val header = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            header
                .put(12)
                .put(0x10)
                .putShort(0)
                .putInt(length)
                .put(".FIT".toByteArray())
            return header.array() + out.toByteArray() + byteArrayOf(0, 0)
        }
    }

    private val session = listOf(2 to 4, 5 to 1, 7 to 4, 9 to 4, 11 to 2, 16 to 1, 200 to 3)

    /** 23:30 in UTC on Sunday. */
    private val began = Instant.parse("2027-01-10T23:30:00Z").epochSecond - 631_065_600

    @Test
    fun `the session of a watch is found among everything else`() {
        listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN).forEach { order ->
            val file =
                Fit(order)
                    .define(0, 20, listOf(253 to 4, 3 to 1), others = listOf(2))
                    .data(0, began to 4, 99L to 1, 7L to 2)
                    .define(1, 18, session)
                    // A header with a time inside uses the types 0 to 3 as well.
                    .data(0x80 or (0 shl 5) or 9, began to 4, 98L to 1, 7L to 2)
                    .data(1, began to 4, 2L to 1, 3_600_500L to 4, 2_512_300L to 4, 640L to 2, 133L to 1, 0L to 3)
                    .file()

            read(file) shouldBe
                HealthFile(
                    Source.FIT,
                    listOf(
                        FoundWorkout(
                            Instant.parse("2027-01-10T23:30:00Z"),
                            monday,
                            label("Cycling"),
                            Seconds(3_600),
                            Measured(Metres(25_123), 640, 133),
                        ),
                    ),
                    emptyList(),
                )
        }
    }

    @Test
    fun `what a watch does not know is not there`() {
        val unknown = Fit(ByteOrder.LITTLE_ENDIAN).define(0, 18, session)
        val nothing = 0xFFFFFFFFL
        unknown.data(0, began to 4, 0xFFL to 1, nothing to 4, nothing to 4, 0xFFFFL to 2, 0xFFL to 1, 0L to 3)

        read(unknown.file()).workouts.single().let { listOf(it.title, it.time, it.measured) } shouldBe
            listOf(label("Workout"), null, Measured())
    }

    @Test
    fun `other and broken files are refused`() {
        val cut = Fit(ByteOrder.LITTLE_ENDIAN).define(0, 18, session).data(0, began to 4)
        val undefined = Fit(ByteOrder.LITTLE_ENDIAN).data(3, 1L to 1)
        val files =
            listOf(
                ByteArray(0),
                "hello".toByteArray(),
                "<html/>".toByteArray(),
                "<HealthData><Record".toByteArray(),
                health(record("QuantityTypeIdentifierStepCount", "1", start = "yesterday")).toByteArray(),
                zipOf("photo.jpg" to "x"),
                "PK and nothing else".toByteArray(),
                zipOf("photo.jpg" to "x".repeat(9_000), "export.xml" to health("")).copyOf(60),
                gpx("<trk><name>No points</name></trk>").toByteArray(),
                gpx("<trk><trkseg><trkpt/></trkseg></trk>").toByteArray(),
                cut.file(),
                undefined.file(),
                cut.file(length = 9_999),
                Fit(ByteOrder.LITTLE_ENDIAN).file(),
            )
        files.forEach { shouldThrow<UnreadableFile> { read(it) } }
        read(health("")).let { it.workouts + it.figures }.shouldBeEmpty()
    }

    @Test
    fun `a watch file with fields that have no size is refused`() {
        val endless = Fit(ByteOrder.LITTLE_ENDIAN).define(0, 18, List(200) { 1 to 0 })
        shouldThrow<UnreadableFile> { read(endless.file()) }
    }

    @Test
    fun `what is skipped in a zip counts too`() {
        val content = zipOf("skipped.bin" to "x".repeat(100_000), "export.xml" to "y")
        val zip = CountedZip(content.inputStream(), 99_999)
        zip.nextEntry.name shouldBe "skipped.bin"
        shouldThrow<UnreadableFile> { zip.nextEntry }
        CountedZip(content.inputStream(), 100_001).use { all ->
            List(2) { all.nextEntry.name } shouldBe listOf("skipped.bin", "export.xml")
        }
    }

    @Test
    fun `files that are made to fill the memory are refused`() {
        val steps = "QuantityTypeIdentifierStepCount"
        val workout = """<Workout startDate="2027-01-11 10:00:00 +0100" endDate="2027-01-11 11:00:00 +0100"/>"""
        val files =
            listOf(
                gpx("<trk><name>${"x".repeat(1_100_000)}</name></trk>"),
                "<HealthData>" + "<a>".repeat(100),
                health(record(steps, "1", source = "x".repeat(201))),
                health("<!--${"<a".repeat(600_000)}-->"),
                health((1..2_100).joinToString("") { "<a$it/>" }),
                gpx("<trk><name>${"x".repeat(9_000)}<!---->${"x".repeat(9_000)}</name></trk>"),
                gpx("<trk><name>${"<![CDATA[${"<x".repeat(3_000)}]]>".repeat(3)}</name></trk>"),
                health(workout.repeat(20_001)),
            )
        files.forEach { shouldThrow<UnreadableFile> { read(it) } }
        read(health(workout.repeat(20_000))).workouts.size shouldBe 20_000
    }

    @Test
    fun `a file cannot make us read others`() {
        val sneaky =
            """
            <!DOCTYPE gpx [<!ENTITY secret SYSTEM "file:///etc/hostname">]>
            <gpx><trk><name>&secret;</name><trkseg>${point(40.0, "2027-01-10T23:30:00Z")}</trkseg></trk></gpx>
            """.trimIndent()
        val title = runCatching { read(sneaky).workouts.single().title }.getOrNull()
        title.let { it == null || it == label("Workout") } shouldBe true
    }
}
