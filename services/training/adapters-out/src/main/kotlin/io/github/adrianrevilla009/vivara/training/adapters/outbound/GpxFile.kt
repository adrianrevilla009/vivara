package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.training.application.UnreadableFile
import io.github.adrianrevilla009.vivara.training.domain.FoundWorkout
import io.github.adrianrevilla009.vivara.training.domain.HealthFile
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Source
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneId
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Tracks of GPS points. Only length, time and heart rate are kept, never where somebody was. */
internal class GpxFile(
    private val zone: ZoneId,
) {
    private class Track {
        var name: Label? = null
        var first: OffsetDateTime? = null
        var last: OffsetDateTime? = null
        var metres = 0.0
        private var beats = 0.0
        private var measurements = 0
        val heartRate get() = if (measurements > 0) beats / measurements else null
        private var before: Pair<Double, Double>? = null

        fun move(
            latitude: Double,
            longitude: Double,
        ) {
            before?.let { metres += distance(it, latitude to longitude) }
            before = latitude to longitude
        }

        /** Between two parts of a track nobody was measured. */
        fun pause() {
            before = null
        }

        fun beat(rate: Double) {
            beats += rate
            measurements++
        }

        fun at(time: OffsetDateTime) {
            if (first == null) first = time
            last = time
        }
    }

    fun read(xml: XMLStreamReader): HealthFile {
        val tracks = mutableListOf<Track>()
        while (xml.hasNext()) {
            if (xml.next() != XMLStreamConstants.START_ELEMENT) continue
            if (xml.localName == "trk") tracks.addFound(Track()) else tracks.lastOrNull()?.let { read(xml, it) }
        }
        val workouts = tracks.mapNotNull { it.toWorkout() }
        if (workouts.isEmpty()) throw UnreadableFile("No track with times")
        return HealthFile(Source.GPX, workouts, emptyList())
    }

    private fun read(
        xml: XMLStreamReader,
        track: Track,
    ) {
        when (xml.localName) {
            "name" -> track.name = track.name ?: Label.of(xml.shortText().take(Label.LONGEST))
            "trkseg" -> track.pause()
            "trkpt" -> track.move(xml.number("lat"), xml.number("lon"))
            "time" -> track.at(OffsetDateTime.parse(xml.shortText()))
            "hr" -> xml.shortText().toDoubleOrNull()?.let(track::beat)
        }
    }

    private fun XMLStreamReader.number(name: String) =
        attribute(name)?.toDoubleOrNull() ?: throw UnreadableFile("A point without a place")

    /** Null without any time. */
    private fun Track.toWorkout(): FoundWorkout? =
        first?.let { from ->
            FoundWorkout(
                from.toInstant(),
                from.atZoneSameInstant(zone).toLocalDate(),
                name ?: WORKOUT,
                secondsOf(Duration.between(from, last).seconds),
                measured(metres, null, heartRate),
            )
        }

    private companion object {
        const val RADIUS_OF_THE_EARTH = 6_371_000.0

        /** The haversine formula: along the surface, without hills. */
        fun distance(
            from: Pair<Double, Double>,
            to: Pair<Double, Double>,
        ): Double {
            val (north, south) = Math.toRadians(from.first) to Math.toRadians(to.first)
            val across = Math.toRadians(to.second - from.second)
            val chord = sin((south - north) / 2).pow(2) + cos(north) * cos(south) * sin(across / 2).pow(2)
            return 2 * RADIUS_OF_THE_EARTH * asin(sqrt(chord))
        }
    }
}
