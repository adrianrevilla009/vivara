package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.Photo
import io.github.adrianrevilla009.vivara.photoanalysis.application.Photos
import org.springframework.stereotype.Component
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.imageio.ImageReadParam
import javax.imageio.ImageReader
import javax.imageio.stream.ImageInputStream

/**
 * Draws the picture anew. What else a file carries (place, device, time, or something that
 * is no picture at all) does not survive that. The app turns photos upright before it sends them.
 */
@Component
class PhotoFiles : Photos {
    override fun prepare(file: ByteArray): Photo? =
        runCatching { decode(file) }.getOrNull()?.let { Photo(encode(smaller(it))) }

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
            if (reader.isReasonable()) reader.read(0, reader.thinnedOut()) else null
        } finally {
            reader.dispose()
        }

    /** Reads every second or third pixel of a large photo, which would fill the memory otherwise. */
    private fun ImageReader.thinnedOut(): ImageReadParam {
        val step = (maxOf(getWidth(0), getHeight(0)) / (2 * LONGEST_SIDE)).coerceAtLeast(1)
        return defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) }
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
        const val MOST_PIXELS = 25_000_000L
    }
}
