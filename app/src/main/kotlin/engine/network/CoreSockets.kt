// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.network

import java.net.Inet6Address
import java.net.InetAddress

/** One established TCP connection of the proxy core, read from the core's own socket table. */
internal data class CoreSocketEndpoint(
    val remoteAddress: InetAddress,
    val remotePort: Int,
    val inode: Long,
)

private const val TcpEstablished = "01"

/**
 * Parses `/proc/<pid>/net/tcp` ([ipv6] = false) or `/proc/<pid>/net/tcp6` ([ipv6] = true) and keeps
 * the established connections. The header line and every non-established state are skipped.
 */
internal fun parseProcNetSockets(content: String, ipv6: Boolean): List<CoreSocketEndpoint> {
    return content.lineSequence().mapNotNull { line ->
        val fields = line.trim().split(ProcNetFields)
        if (fields.size < 10 || !fields[0].endsWith(":")) return@mapNotNull null
        if (fields[3] != TcpEstablished) return@mapNotNull null
        val remote = fields[2]
        val separator = remote.lastIndexOf(':')
        if (separator <= 0) return@mapNotNull null
        val address = decodeProcNetAddress(remote.substring(0, separator), ipv6) ?: return@mapNotNull null
        val port = remote.substring(separator + 1).toIntOrNull(16) ?: return@mapNotNull null
        if (port !in 1..65535) return@mapNotNull null
        val inode = fields[9].toLongOrNull() ?: return@mapNotNull null
        CoreSocketEndpoint(remoteAddress = address, remotePort = port, inode = inode)
    }.toList()
}

/** Socket inodes a process owns, from `ls -l /proc/<pid>/fd` or readlink output. */
internal fun parseSocketInodes(text: String): Set<Long> =
    SocketInodeRegex.findAll(text).mapNotNull { match -> match.groupValues[1].toLongOrNull() }.toSet()

private fun decodeProcNetAddress(hex: String, ipv6: Boolean): InetAddress? = runCatching {
    if (ipv6) {
        if (hex.length != 32) return null
        val bytes = ByteArray(16)
        // Each 32-bit word is printed in host byte order, so reverse it back to network order.
        for (word in 0 until 4) {
            for (index in 0 until 4) {
                val value = hex.substring(word * 8 + index * 2, word * 8 + index * 2 + 2).toInt(16)
                bytes[word * 4 + (3 - index)] = value.toByte()
            }
        }
        // Dual-stack sockets report IPv4 peers as IPv4-mapped IPv6; unwrap them so the peer
        // compares equal to the IPv4 literal the entry resolution produced.
        InetAddress.getByAddress(bytes).unwrapIpv4Mapped()
    } else {
        if (hex.length != 8) return null
        val bytes = ByteArray(4)
        for (index in 0 until 4) {
            val value = hex.substring(index * 2, index * 2 + 2).toInt(16)
            bytes[3 - index] = value.toByte()
        }
        InetAddress.getByAddress(bytes)
    }
}.getOrNull()

/** Unwraps an IPv4-mapped IPv6 address to its IPv4 form; any other address is returned as is. */
internal fun InetAddress.unwrapIpv4Mapped(): InetAddress {
    if (this !is Inet6Address) return this
    val bytes = address
    val mapped = bytes.size == 16 &&
        bytes.copyOfRange(0, 10).all { byte -> byte == 0.toByte() } &&
        bytes[10] == 0xff.toByte() &&
        bytes[11] == 0xff.toByte()
    return if (mapped) {
        runCatching { InetAddress.getByAddress(bytes.copyOfRange(12, 16)) }.getOrDefault(this)
    } else {
        this
    }
}

private val ProcNetFields = Regex("""\s+""")
private val SocketInodeRegex = Regex("""socket:\[(\d+)]""")
