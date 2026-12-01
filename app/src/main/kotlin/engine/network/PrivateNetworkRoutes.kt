// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.network

import java.math.BigInteger
import java.net.InetAddress

internal data class NetworkRouteCidr(val address: String, val prefixLength: Int)

/**
 * Android VPN routes are additive: a default route cannot be combined with private-route
 * exclusions. Enabling private bypass therefore installs the complement of these ranges.
 * The work happens before a packet reaches Mihomo, clash-rs, meow-rs or hev-tun.
 */
internal object PrivateNetworkRoutes {
    private val ipv4Excluded = listOf(
        "0.0.0.0/8",
        "10.0.0.0/8",
        "100.64.0.0/10",
        "127.0.0.0/8",
        "169.254.0.0/16",
        "172.16.0.0/12",
        "192.168.0.0/16",
        "224.0.0.0/4",
        "240.0.0.0/4",
    )
    private val ipv6Excluded = listOf(
        "::/128",
        "::1/128",
        "::ffff:0:0/96",
        "fc00::/7",
        "fe80::/10",
        "ff00::/8",
    )

    val ipv4: List<NetworkRouteCidr> by lazy { complement("0.0.0.0/0", ipv4Excluded) }
    val ipv6: List<NetworkRouteCidr> by lazy { complement("::/0", ipv6Excluded) }

    private fun complement(root: String, excluded: List<String>): List<NetworkRouteCidr> {
        var routes = listOf(root)
        excluded.forEach { cidr ->
            val range = cidr.toRange()
            routes = routes.flatMap { route ->
                val current = route.toRange()
                when {
                    current.end < range.start || current.start > range.end -> listOf(route)
                    range.start <= current.start && range.end >= current.end -> emptyList()
                    else -> buildList {
                        if (current.start < range.start) addRange(current.start, range.start - BigInteger.ONE, current.bitLength)
                        if (range.end < current.end) addRange(range.end + BigInteger.ONE, current.end, current.bitLength)
                    }.map { "${it.address}/${it.prefixLength}" }
                }
            }
        }
        return routes.map { it.toCidr() }
    }

    private fun MutableList<NetworkRouteCidr>.addRange(
        start: BigInteger,
        end: BigInteger,
        bitLength: Int,
    ) {
        var cursor = start
        while (cursor <= end) {
            val remaining = end - cursor + BigInteger.ONE
            val alignmentBits = if (cursor == BigInteger.ZERO) remaining.bitLength() else cursor.getLowestSetBit()
            val blockBits = minOf(alignmentBits, remaining.bitLength())
            val size = BigInteger.ONE.shiftLeft(blockBits - 1)
            add(NetworkRouteCidr(formatAddress(cursor, bitLength), bitLength - blockBits + 1))
            cursor += size
        }
    }

    private fun String.toRange(): AddressRange {
        val address = substringBefore('/')
        val prefix = substringAfter('/').toInt()
        val bytes = parseNumericAddress(address)
        val bitLength = bytes.size * 8
        val value = BigInteger(1, bytes)
        val hostBits = bitLength - prefix
        val size = BigInteger.ONE.shiftLeft(hostBits)
        return AddressRange(value, value + size - BigInteger.ONE, bitLength)
    }

    private fun NetworkRouteCidr.toRange(): AddressRange = "${address}/${prefixLength}".toRange()

    private fun AddressRange.toCidr(): NetworkRouteCidr {
        val remaining = end - start + BigInteger.ONE
        val alignmentBits = if (start == BigInteger.ZERO) remaining.bitLength() else start.getLowestSetBit()
        val blockBits = minOf(alignmentBits, remaining.bitLength())
        return NetworkRouteCidr(formatAddress(start, bitLength), bitLength - blockBits + 1)
    }

    private fun parseNumericAddress(address: String): ByteArray {
        if (':' !in address) return InetAddress.getByName(address).address
        val halves = address.split("::", limit = 2)
        fun parseSide(side: String): List<String> {
            val groups = side.split(':').filter(String::isNotEmpty).toMutableList()
            val mappedIndex = groups.indexOfFirst { '.' in it }
            if (mappedIndex >= 0) {
                val ipv4 = InetAddress.getByName(groups[mappedIndex]).address
                groups[mappedIndex] = ((ipv4[0].toInt() and 0xff) shl 8 or (ipv4[1].toInt() and 0xff)).toString(16)
                groups.add(mappedIndex + 1, ((ipv4[2].toInt() and 0xff) shl 8 or (ipv4[3].toInt() and 0xff)).toString(16))
            }
            return groups
        }
        val left = parseSide(halves[0])
        val right = parseSide(halves.getOrNull(1).orEmpty())
        val missing = 8 - left.size - right.size
        val expanded = if (halves.size == 2) left + List(missing) { "0" } + right else left
        val bytes = ByteArray(16)
        expanded.forEachIndexed { index, group ->
            val value = group.toInt(16)
            bytes[index * 2] = (value shr 8).toByte()
            bytes[index * 2 + 1] = value.toByte()
        }
        return bytes
    }

    private fun formatAddress(value: BigInteger, bitLength: Int): String {
        val bytes = ByteArray(bitLength / 8)
        val encoded = value.toByteArray()
        val sourceOffset = maxOf(0, encoded.size - bytes.size)
        val length = minOf(bytes.size, encoded.size)
        encoded.copyInto(bytes, bytes.size - length, sourceOffset, sourceOffset + length)
        return InetAddress.getByAddress(bytes).hostAddress
    }

    private data class AddressRange(val start: BigInteger, val end: BigInteger, val bitLength: Int)
}
