package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Gives out only so many bytes per record: a file that unpacks into one endless
 * line or element fails instead of filling the memory.
 */
internal class Rationed(
    source: InputStream,
    private val perRecord: Int = RECORD_BYTES,
) : FilterInputStream(source) {
    private var left = perRecord

    /** Call it after each record. */
    fun next() {
        left = perRecord
    }

    override fun read(): Int = super.read().also { if (it >= 0) take(1) }

    override fun read(
        target: ByteArray,
        offset: Int,
        length: Int,
    ): Int = super.read(target, offset, length).also { if (it > 0) take(it) }

    private fun take(bytes: Int) {
        left -= bytes
        if (left < 0) throw IOException("A record is larger than $perRecord bytes")
    }

    private companion object {
        const val RECORD_BYTES = 8_388_608
    }
}
