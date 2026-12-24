package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.Photo
import io.github.adrianrevilla009.vivara.photoanalysis.application.Photos
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import org.springframework.stereotype.Component
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.imageio.ImageReader
import javax.imageio.stream.ImageInputStream

/**
 * Draws the picture anew. What else a file carries (place, device, time, or something that
 * is no picture at all) does not survive that. The app turns photos upright before it sends them.
 */
@Component
class PhotoFiles : Photos {
    /** A small file can need a lot of memory while it is read, so one at a time. */
    private val turn = Semaphore(1, true)

    /** So that nobody has more than one place in the row of those who wait for it. */
    private val waiting = ConcurrentHashMap.newKeySet<ActorId>()

    override fun prepare(
        person: ActorId,
        file: ByteArray,
    ): Photo? {
        if (!waiting.add(person)) throw PlatformException(PlatformErrors.RATE_LIMITED, "Wait for your other photo.")
        try {
            return if (file.scans() > MOST_SCANS) null else inTurn { read(file) }
        } finally {
            waiting -= person
        }
    }

    private fun <T> inTurn(work: () -> T): T {
        if (!turn.tryAcquire(LONGEST_WAIT, TimeUnit.SECONDS)) {
            throw PlatformException(
                PlatformErrors.UNAVAILABLE,
                "Many photos are read right now. Try again in a minute.",
            )
        }
        try {
            return work()
        } finally {
            turn.release()
        }
    }

    private fun read(file: ByteArray): Photo? {
        val picture = runCatching { decode(file) }.getOrElse { if (it is Error) throw it else null }
        return picture?.let { Photo(encode(smaller(it))) }
    }

    /** A JPEG may refine the same picture again and again, which takes long; cameras do it ten times at most. */
    private fun ByteArray.scans() = (1..lastIndex).count { this[it - 1] == MARKER && this[it] == SCAN }

    /** Broken files surface in the decoders in many ways. */
    private fun decode(file: ByteArray): BufferedImage? =
        ImageIO.createImageInputStream(ByteArrayInputStream(file)).use { input ->
            ImageIO
                .getImageReaders(input)
                .asSequence()
                .firstOrNull { it.formatName.lowercase() in FORMATS }
                ?.let { read(input, it) }
        }

    private fun read(
        input: ImageInputStream,
        reader: ImageReader,
    ): BufferedImage? =
        try {
            reader.input = input
            // A small file can claim a huge picture, so its size is read before its pixels.
            if (reader.isReasonable()) reader.read(0) else null
        } finally {
            reader.dispose()
        }

    private fun ImageReader.isReasonable(): Boolean {
        val width = getWidth(0)
        val height = getHeight(0)
        return minOf(width, height) >= SMALLEST_SIDE && width.toLong() * height <= MOST_PIXELS
    }

    private fun smaller(picture: BufferedImage): BufferedImage {
        val scale = minOf(1.0, LONGEST_SIDE.toDouble() / maxOf(picture.width, picture.height))
        val width = (picture.width * scale).toInt().coerceAtLeast(1)
        val height = (picture.height * scale).toInt().coerceAtLeast(1)
        return BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).also { target ->
            val canvas = target.createGraphics()
            canvas.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            canvas.drawImage(picture, 0, 0, width, height, Color.WHITE, null)
            canvas.dispose()
        }
    }

    private fun encode(picture: BufferedImage): ByteArray =
        ByteArrayOutputStream().also { check(ImageIO.write(picture, "jpg", it)) { "No JPEG encoder" } }.toByteArray()

    private companion object {
        val FORMATS = setOf("jpeg", "jpg", "png")
        const val SMALLEST_SIDE = 64
        const val LONGEST_SIDE = 768
        const val MOST_PIXELS = 4_200_000L
        const val LONGEST_WAIT = 10L
        const val MARKER = 0xFF.toByte()
        const val SCAN = 0xDA.toByte()
        const val MOST_SCANS = 100
    }
}
