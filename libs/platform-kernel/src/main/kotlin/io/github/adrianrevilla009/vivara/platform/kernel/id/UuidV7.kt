package io.github.adrianrevilla009.vivara.platform.kernel.id

import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.security.SecureRandom
import java.time.Instant
import java.util.Random
import java.util.UUID

/**
 * RFC 9562 version 7 UUIDs: a 48-bit Unix millisecond timestamp followed by
 * random bits, so ids sort by creation time and index well in B-trees.
 */
class UuidV7(
    private val time: TimeSource = TimeSource.system(),
    private val random: Random = SecureRandom(),
) {
    fun next(): UUID {
        val millis = time.now().toEpochMilli()
        require(millis in 0..MAX_TIMESTAMP) { "Timestamp out of the UUIDv7 range: $millis" }
        val randA = random.nextInt() and RAND_A_MASK
        val randB = random.nextLong() and RAND_B_MASK
        val msb = (millis shl TIMESTAMP_SHIFT) or VERSION_BITS or randA.toLong()
        val lsb = VARIANT_BITS or randB
        return UUID(msb, lsb)
    }

    companion object {
        private const val TIMESTAMP_SHIFT = 16
        private const val MAX_TIMESTAMP = (1L shl 48) - 1
        private const val VERSION_BITS = 0x7000L
        private const val RAND_A_MASK = 0x0FFF
        private const val RAND_B_MASK = 0x3FFF_FFFF_FFFF_FFFFL
        private const val VARIANT_BITS = Long.MIN_VALUE // binary 10 in the top two bits
        private const val VERSION_7 = 7

        private val default = UuidV7()

        /** A new id from the system clock and a secure random source. */
        fun generate(): UUID = default.next()

        /** The creation instant encoded in a version 7 [uuid]. */
        fun instantOf(uuid: UUID): Instant {
            require(uuid.version() == VERSION_7) { "Not a version 7 UUID: $uuid" }
            return Instant.ofEpochMilli(uuid.mostSignificantBits ushr TIMESTAMP_SHIFT)
        }
    }
}
