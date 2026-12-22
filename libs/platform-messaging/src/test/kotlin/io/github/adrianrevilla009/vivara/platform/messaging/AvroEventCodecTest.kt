package io.github.adrianrevilla009.vivara.platform.messaging

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.apache.avro.Schema
import org.apache.avro.generic.GenericRecordBuilder
import org.junit.jupiter.api.Test

class AvroEventCodecTest {
    private fun schema(vararg fields: String): Schema =
        Schema.Parser().parse("""{"type":"record","name":"Paid","namespace":"t","fields":[${fields.joinToString()}]}""")

    private val name = """{"name":"name","type":"string"}"""
    private val note = """{"name":"note","type":["null","string"],"default":null}"""
    private val required = """{"name":"amount","type":"long"}"""

    private fun AvroEventCodec.encodeName(value: String) =
        encode(GenericRecordBuilder(schema).set("name", value).build())

    @Test
    fun `a record survives encoding and decoding`() {
        val codec = AvroEventCodec(listOf(schema(name)))

        codec.decode(codec.encodeName("Ana"))["name"].toString() shouldBe "Ana"
    }

    @Test
    fun `messages of an older revision stay readable`() {
        val old = AvroEventCodec(listOf(schema(name)))
        val new = AvroEventCodec(listOf(schema(name), schema(name, note)))

        val record = new.decode(old.encodeName("Ana"))

        record["name"].toString() shouldBe "Ana"
        record["note"] shouldBe null
    }

    @Test
    fun `an incompatible revision is refused`() {
        shouldThrow<IllegalArgumentException> { AvroEventCodec(listOf(schema(name), schema(name, required))) }
            .message shouldContain "Revision 2 of t.Paid cannot read revision 1"
    }

    @Test
    fun `garbage and unknown schemas are malformed events`() {
        val codec = AvroEventCodec(listOf(schema(name)))
        val unknown = AvroEventCodec(listOf(schema(required, name)))
        val foreign = unknown.encode(GenericRecordBuilder(unknown.schema).set("amount", 1L).set("name", "x").build())

        listOf(byteArrayOf(), byteArrayOf(1, 2, 3), foreign, codec.encodeName("Ana").copyOf(11)).forEach {
            shouldThrow<MalformedEventException> { codec.decode(it) }
        }
    }

    @Test
    fun `revisions load in order from the classpath and must exist`() {
        AvroEventCodec
            .load("events/sample/v1")
            .schema.fields
            .map { it.name() } shouldBe listOf("name", "note")
        shouldThrow<IllegalArgumentException> { AvroEventCodec.load("events/missing/v1") }
    }
}
