package io.github.adrianrevilla009.vivara.training.adapters.outbound

import io.github.adrianrevilla009.vivara.training.application.HealthFiles
import io.github.adrianrevilla009.vivara.training.application.UnreadableFile
import io.github.adrianrevilla009.vivara.training.domain.HealthFile
import org.springframework.stereotype.Component
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.FilterInputStream
import java.io.InputStream
import java.time.DateTimeException
import java.time.ZoneId
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader
import javax.xml.stream.util.StreamReaderDelegate

/** Tells the kinds of files apart by their first bytes, whatever they are called. */
@Component
class HealthFileReader : HealthFiles {
    override fun read(
        content: InputStream,
        zone: ZoneId,
    ): HealthFile {
        val input = BufferedInputStream(content)
        input.mark(FIRST)
        val first = input.readNBytes(FIRST)
        input.reset()
        val file =
            runCatching {
                when {
                    first.isFit() -> FitFile(zone).read(input)
                    first.isZip() -> fromZip(input, zone)
                    else -> fromXml(input, zone)
                }
            }
        return file.getOrElse { throw if (it.isAboutTheFile()) UnreadableFile("Broken", it) else it }
    }

    /** Broken XML or zip, a wrong time, a wrong value. Other failures are ours, or those of the connection. */
    private fun Throwable.isAboutTheFile() =
        this is XMLStreamException || this is ZipException || this is EOFException ||
            this is DateTimeException || this is IllegalArgumentException

    /** The export of Apple Health holds one large file, whose name depends on the language, and others beside it. */
    private fun fromZip(
        input: InputStream,
        zone: ZoneId,
    ): HealthFile {
        val zip = CountedZip(input, MOST_UNPACKED)
        val names = generateSequence { zip.nextEntry }.take(MOST_ENTRIES)
        val export = names.firstOrNull { it.name.endsWith(".xml") && !it.name.endsWith("_cda.xml") }
        if (export == null) throw UnreadableFile("No export in the zip")
        return fromXml(zip, zone)
    }

    private fun fromXml(
        input: InputStream,
        zone: ZoneId,
    ): HealthFile {
        val limited = Limited(input, MOST_UNPACKED)
        val xml = Watched(XML.createXMLStreamReader(limited), limited)
        while (xml.hasNext() && xml.eventType != XMLStreamConstants.START_ELEMENT) xml.next()
        return when (xml.takeIf { it.isStartElement }?.localName) {
            "HealthData" -> AppleHealthExport().read(xml)
            "gpx" -> GpxFile(zone).read(xml)
            else -> throw UnreadableFile("Another kind of file")
        }
    }

    private fun ByteArray.isZip() = size > 1 && this[0] == 'P'.code.toByte() && this[1] == 'K'.code.toByte()

    private fun ByteArray.isFit() = size == FIRST && String(this, FIT_AT, FIT.length, Charsets.US_ASCII) == FIT

    private companion object {
        const val FIRST = 12
        const val FIT_AT = 8
        const val FIT = ".FIT"
        const val MOST_ENTRIES = 1000

        /** A zip can hold far more than it weighs. Ten years of a watch are about 2 GB. */
        const val MOST_UNPACKED = 4_000_000_000L

        /** A track has seven levels. */
        const val DEEPEST = 50

        /** Never follows what a file points to. */
        val XML: XMLInputFactory =
            XMLInputFactory.newDefaultFactory().apply {
                setProperty(XMLInputFactory.SUPPORT_DTD, false)
                setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
                setProperty("jdk.xml.maxElementDepth", DEEPEST)
            }
    }
}

/** Counts what comes out, also of the entries that nobody wants: they are unpacked too, to find where they end. */
internal class CountedZip(
    input: InputStream,
    private var left: Long,
) : ZipInputStream(input) {
    override fun read(
        into: ByteArray,
        offset: Int,
        length: Int,
    ): Int =
        super.read(into, offset, length).also {
            left -= it
            if (left < 0) throw UnreadableFile("Too much in the zip")
        }
}

internal fun <T> MutableList<T>.addFound(one: T) {
    if (size >= MOST_WORKOUTS) throw UnreadableFile("More workouts than a person has")
    add(one)
}

private const val MOST_WORKOUTS = 20_000

/**
 * Ends the reading of XML that is made to fill the memory: too much of it, or too much of it for one step of the
 * parser, as with a comment, a text or an attribute without an end.
 */
private class Limited(
    input: InputStream,
    private var left: Long,
) : FilterInputStream(input) {
    private var ofThisStep = 0

    fun next() {
        ofThisStep = 0
    }

    override fun read(): Int = super.read().also { if (it >= 0) count(1) }

    override fun read(
        into: ByteArray,
        offset: Int,
        length: Int,
    ): Int = super.read(into, offset, length).also { if (it > 0) count(it) }

    private fun count(bytes: Int) {
        left -= bytes
        ofThisStep += bytes
        if (left < 0 || ofThisStep > LONGEST) throw UnreadableFile("Too much in the file")
    }

    private companion object {
        /** Bytes; an element of a real file has some hundred. */
        const val LONGEST = 1_000_000
    }
}

/** The parser remembers each name it ever saw, so a file with new ones all the time would fill the memory too. */
private class Watched(
    xml: XMLStreamReader,
    private val input: Limited,
) : StreamReaderDelegate(xml) {
    private val names = mutableSetOf<String?>()

    override fun next(): Int {
        input.next()
        val event = super.next()
        when (event) {
            XMLStreamConstants.START_ELEMENT -> {
                names += localName
                repeat(attributeCount) { names += getAttributeLocalName(it) }
                repeat(namespaceCount) { names += listOf(getNamespacePrefix(it), getNamespaceURI(it)) }
            }

            XMLStreamConstants.PROCESSING_INSTRUCTION -> {
                names += piTarget
            }
        }
        if (names.size > MOST_NAMES) throw UnreadableFile("More names than a format has")
        return event
    }

    private companion object {
        const val MOST_NAMES = 2_000
    }
}

/** The text up to the end of this element, which is short in every file we know. */
internal fun XMLStreamReader.shortText(): String {
    val text = StringBuilder()
    while (next() != XMLStreamConstants.END_ELEMENT) {
        if (isStartElement) throw UnreadableFile("An element where a text should be")
        if (isCharacters) text.append(this.text)
        if (text.length > LONGEST_TEXT) throw UnreadableFile("Too long a text")
    }
    return text.toString()
}

private const val LONGEST_TEXT = 10_000

internal fun XMLStreamReader.attribute(name: String): String? = getAttributeValue(null, name)
