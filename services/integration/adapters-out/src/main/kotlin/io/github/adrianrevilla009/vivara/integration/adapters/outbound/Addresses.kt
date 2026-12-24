package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Tells addresses of the public internet from those of our own network, which nobody outside may make us call. */
internal object Addresses {
    fun isPublic(address: InetAddress): Boolean =
        when (address) {
            is Inet4Address -> CLOSED_V4.none { address.address.isIn(it) }

            // Only the part of version 6 that is given out, and in it none that hides one of version 4.
            is Inet6Address -> address.address.isIn(GLOBAL_V6) && CLOSED_V6.none { address.address.isIn(it) }

            else -> false
        }

    private class Range(
        val start: ByteArray,
        val bits: Int,
    )

    private fun ByteArray.isIn(range: Range): Boolean =
        (0 until range.bits).all { bit ->
            val mask = 1 shl (Byte.SIZE_BITS - 1 - bit % Byte.SIZE_BITS)
            val index = bit / Byte.SIZE_BITS
            this[index].toInt() and mask == range.start[index].toInt() and mask
        }

    private fun range(text: String): Range {
        val (start, bits) = text.split("/")
        return Range(InetAddress.getByName(start).address, bits.toInt())
    }

    private val CLOSED_V4 =
        listOf(
            "0.0.0.0/8",
            "10.0.0.0/8",
            "100.64.0.0/10",
            "127.0.0.0/8",
            "169.254.0.0/16",
            "172.16.0.0/12",
            "192.0.0.0/24",
            "192.0.2.0/24",
            "192.88.99.0/24",
            "192.168.0.0/16",
            "198.18.0.0/15",
            "198.51.100.0/24",
            "203.0.113.0/24",
            "224.0.0.0/3",
        ).map(::range)
    private val GLOBAL_V6 = range("2000::/3")
    private val CLOSED_V6 = listOf("2001::/23", "2001:db8::/32", "2002::/16").map(::range)
}
