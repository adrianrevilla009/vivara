package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.imageio.ImageIO

class PhotoFilesTest {
    private val photos = PhotoFiles()
    private val ana = ActorId.new()

    private fun file(
        width: Int,
        height: Int,
        format: String,
        type: Int = BufferedImage.TYPE_INT_RGB,
        color: Color = Color.GREEN,
    ): ByteArray {
        val picture = BufferedImage(width, height, type)
        picture.createGraphics().apply {
            this.color = color
            fillRect(0, 0, width, height)
            dispose()
        }
        return ByteArrayOutputStream().also { check(ImageIO.write(picture, format, it)) }.toByteArray()
    }

    private fun pictureOf(file: ByteArray): BufferedImage =
        ImageIO.read(ByteArrayInputStream(checkNotNull(photos.prepare(ana, file)).jpeg))

    private fun sizeOf(file: ByteArray) = pictureOf(file).run { width to height }

    @Test
    fun `photos get small and keep their shape`() {
        sizeOf(file(1536, 1024, "jpg")) shouldBe (768 to 512)
        sizeOf(file(1024, 1536, "png")) shouldBe (512 to 768)
        sizeOf(file(100, 64, "png")) shouldBe (100 to 64)
        sizeOf(file(2800, 1400, "jpg")) shouldBe (768 to 384)
    }

    @Test
    fun `what is transparent gets white, not black`() {
        val clear = file(64, 64, "png", BufferedImage.TYPE_INT_ARGB, Color(0, 0, 0, 0))

        Color(pictureOf(clear).getRGB(30, 30)).red shouldBeGreaterThan 250
    }

    @Test
    fun `nothing but the picture is kept`() {
        val jpeg = file(200, 200, "jpg")
        val place = "Exif\u0000\u0000GPS 40.4168 -3.7038".toByteArray()
        val segment = byteArrayOf(-1, 0xE1.toByte(), 0, (place.size + 2).toByte()) + place
        val told = jpeg.copyOfRange(0, 2) + segment + jpeg.copyOfRange(2, jpeg.size) + "<script>".toByteArray()

        val kept = String(checkNotNull(photos.prepare(ana, told)).jpeg, Charsets.ISO_8859_1)

        listOf("40.4168", "Exif", "<script>").forEach { kept shouldNotContain it }
    }

    @Test
    fun `what is no reasonable photo is refused`() {
        val png = file(200, 200, "png")
        val files =
            listOf(
                byteArrayOf(),
                "no picture".toByteArray(),
                file(200, 200, "gif"),
                file(63, 200, "png"),
                file(2100, 2100, "png"),
                png.copyOf(60),
                claiming(png, 60_000),
                file(200, 200, "jpg") + ByteArray(202) { if (it % 2 == 0) -1 else 0xDA.toByte() },
            )

        files.map { photos.prepare(ana, it) } shouldBe files.map { null }
    }

    /** The same file, but its header says that it is a square of this [side]. */
    private fun claiming(
        png: ByteArray,
        side: Int,
    ): ByteArray {
        val file = ByteBuffer.wrap(png.copyOf())
        file.putInt(16, side).putInt(20, side)
        val sum = CRC32().apply { update(file.array(), 12, 17) }
        return file.putInt(29, sum.value.toInt()).array()
    }
}
