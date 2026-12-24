package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.training.application.UnreadableFile
import io.github.adrianrevilla009.vivara.training.domain.FoundWorkout
import io.github.adrianrevilla009.vivara.training.domain.HealthFile
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Source
import java.io.InputStream
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneId

/**
 * The file format of sports watches (Flexible and Interoperable Data Transfer). A file is a header and a row of
 * messages; a definition says how the data messages after it are laid out. Only sessions are read, the summaries
 * that a watch writes.
 */
internal class FitFile(
    private val zone: ZoneId,
) {
    private class Field(
        val number: Int,
        val size: Int,
    )

    private class Definition(
        val message: Int,
        val order: ByteOrder,
        val fields: List<Field>,
        /** Of fields that other makers define; they are skipped. */
        val others: Int,
    )

    private val definitions = arrayOfNulls<Definition>(LOCAL_TYPES)
    private val workouts = mutableListOf<FoundWorkout>()

    fun read(input: InputStream): HealthFile {
        val content = messages(input.readNBytes(LARGEST + 1))
        try {
            while (content.hasRemaining()) message(content)
        } catch (failure: BufferUnderflowException) {
            throw UnreadableFile("Ends in the middle", failure)
        }
        if (workouts.isEmpty()) throw UnreadableFile("No session")
        return HealthFile(Source.FIT, workouts, emptyList())
    }

    /** What is between the header and the checksum. */
    private fun messages(file: ByteArray): ByteBuffer {
        val content = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        val header = content.get(0).toInt()
        val end = header + content.getInt(LENGTH_AT)
        val fits = file.size <= LARGEST && header in HEADERS && end in header..file.size
        if (!fits) throw UnreadableFile("Too long, or a broken header")
        return content.position(header).limit(end)
    }

    private fun message(content: ByteBuffer) {
        val head = content.get().toInt()
        when {
            head and COMPRESSED != 0 -> data(content, head shr COMPRESSED_TYPE and COMPRESSED_TYPES)
            head and DEFINITION != 0 -> definitions[head and TYPES] = definition(content, head and OTHERS != 0)
            else -> data(content, head and TYPES)
        }
    }

    private fun definition(
        content: ByteBuffer,
        hasOthers: Boolean,
    ): Definition {
        content.get()
        val order = if (content.get().toInt() == 0) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val message = content.order(order).short.toInt()
        content.order(ByteOrder.LITTLE_ENDIAN)
        val fields = List(content.byte()) { Field(content.byte(), content.byte()).also { content.get() } }
        // Nothing would move on while they are read again and again.
        if (fields.any { it.size == 0 }) throw UnreadableFile("A field without a size")
        val others =
            if (hasOthers) {
                List(content.byte()) {
                    content.get()
                    content.byte().also { content.get() }
                }.sum()
            } else {
                0
            }
        return Definition(message, order, fields, others)
    }

    private fun data(
        content: ByteBuffer,
        type: Int,
    ) {
        val definition = definitions[type] ?: throw UnreadableFile("Data before its definition")
        val values = mutableMapOf<Int, Long>()
        definition.fields.forEach { field ->
            val bytes = ByteArray(field.size).also(content::get)
            numberOf(bytes, definition.order)?.let { values[field.number] = it }
        }
        content.position(content.position() + definition.others)
        if (definition.message == SESSION) session(values)?.let(workouts::addFound)
    }

    /** Null for texts and lists, and for the largest number, with which a watch says that it does not know. */
    private fun numberOf(
        bytes: ByteArray,
        order: ByteOrder,
    ): Long? {
        if (bytes.size !in listOf(1, 2, INT)) return null
        val ordered = if (order == ByteOrder.LITTLE_ENDIAN) bytes.reversed() else bytes.toList()
        val number = ordered.fold(0L) { sum, byte -> sum shl Byte.SIZE_BITS or (byte.toLong() and BYTE) }
        return number.takeIf { it != (1L shl bytes.size * Byte.SIZE_BITS) - 1 }
    }

    private fun session(values: Map<Int, Long>): FoundWorkout? {
        val start = values[START]?.let { Instant.ofEpochSecond(it + EPOCH) } ?: return null
        return FoundWorkout(
            start,
            start.atZone(zone).toLocalDate(),
            SPORTS[values[SPORT]?.toInt()]?.let(Label::of) ?: WORKOUT,
            values[TIME]?.let { secondsOf(it / THOUSANDTHS) },
            measured(
                values[DISTANCE]?.let { it / HUNDREDTHS },
                values[KCAL]?.toDouble(),
                values[HEART_RATE]?.toDouble(),
            ),
        )
    }

    private fun ByteBuffer.byte() = get().toInt() and BYTE.toInt()

    private companion object {
        const val LARGEST = 20_000_000
        const val LENGTH_AT = 4
        val HEADERS = 12..14

        // The first byte of a message.
        const val COMPRESSED = 0x80
        const val COMPRESSED_TYPE = 5
        const val COMPRESSED_TYPES = 0x3
        const val DEFINITION = 0x40
        const val OTHERS = 0x20
        const val TYPES = 0x0F
        const val LOCAL_TYPES = 16

        const val INT = 4
        const val BYTE = 0xFFL

        // The message "session" and its fields.
        const val SESSION = 18
        const val START = 2
        const val SPORT = 5
        const val TIME = 7
        const val DISTANCE = 9
        const val KCAL = 11
        const val HEART_RATE = 16

        /** Times count from the last day of 1989. */
        const val EPOCH = 631_065_600L
        const val THOUSANDTHS = 1000
        const val HUNDREDTHS = 100.0

        val SPORTS =
            mapOf(
                1 to "Running",
                2 to "Cycling",
                4 to "Fitness",
                5 to "Swimming",
                10 to "Training",
                11 to "Walking",
                15 to "Rowing",
                17 to "Hiking",
            )
    }
}
