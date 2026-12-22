package io.github.adrianrevilla009.vivara.platform.messaging

import org.apache.avro.AvroRuntimeException
import org.apache.avro.Schema
import org.apache.avro.SchemaCompatibility
import org.apache.avro.SchemaCompatibility.SchemaCompatibilityType.COMPATIBLE
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericRecord
import org.apache.avro.message.BinaryMessageDecoder
import org.apache.avro.message.BinaryMessageEncoder
import java.io.IOException

/**
 * Encodes and decodes one event type with every revision of its schema
 * (`1.avsc`, `2.avsc`, ...). Messages use Avro's single-object encoding: they
 * carry the fingerprint of the schema that wrote them, so old messages stay
 * readable and no registry is needed at run time (ADR 0007).
 */
class AvroEventCodec(
    revisions: List<Schema>,
) {
    /** The newest revision: what this service writes and reads as. */
    val schema: Schema = requireNotNull(revisions.lastOrNull()) { "An event needs at least one schema revision" }

    private val encoder = BinaryMessageEncoder<GenericRecord>(GenericData.get(), schema)
    private val decoder =
        BinaryMessageDecoder<GenericRecord>(GenericData.get(), schema).apply { revisions.forEach(::addSchema) }

    init {
        revisions.zipWithNext().forEachIndexed { index, (older, newer) ->
            val result = SchemaCompatibility.checkReaderWriterCompatibility(newer, older).type
            require(result == COMPATIBLE) {
                "Revision ${index + 2} of ${schema.fullName} cannot read revision ${index + 1}: use a new version"
            }
        }
    }

    fun encode(record: GenericRecord): ByteArray {
        val buffer = encoder.encode(record)
        return ByteArray(buffer.remaining()).also(buffer::get)
    }

    fun decode(payload: ByteArray): GenericRecord =
        try {
            decoder.decode(payload)
        } catch (failure: IOException) {
            throw MalformedEventException("The payload is not a ${schema.fullName}", failure)
        } catch (failure: AvroRuntimeException) {
            throw MalformedEventException("The payload is not a ${schema.fullName}", failure)
        }

    companion object {
        /** Reads the revisions under a classpath directory such as `events/item-registered/v1`. */
        fun load(
            directory: String,
            loader: ClassLoader = AvroEventCodec::class.java.classLoader,
        ): AvroEventCodec =
            AvroEventCodec(
                generateSequence(1) { it + 1 }
                    .map { loader.getResource("$directory/$it.avsc") }
                    .takeWhile { it != null }
                    .filterNotNull()
                    .map { Schema.Parser().parse(it.readText()) }
                    .toList(),
            )
    }
}
