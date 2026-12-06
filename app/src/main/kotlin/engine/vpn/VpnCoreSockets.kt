// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.vpn

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import engine.network.CoreSocketEndpoint
import engine.network.parseProcNetSockets
import engine.network.parseSocketInodes
import features.logs.AndroidAppLogger
import java.io.File
import java.io.FileDescriptor
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files

/**
 * Established connections of the `:service` process, which hosts the VPN core. The peers are read
 * from the process's own sockets via `getpeername`, because Android 10+ denies apps the
 * `/proc/self/net/tcp*` socket tables; the tables stay as a fallback for older systems and shells.
 */
internal fun sampleCurrentProcessCoreSockets(): List<CoreSocketEndpoint> {
    val fromSockets = readOwnConnectedSocketPeers()
    val fromTables = readEstablishedSocketTables()
    val merged = (fromSockets + fromTables)
        .distinctBy { endpoint -> "${endpoint.remoteAddress.hostAddress}|${endpoint.remotePort}" }
    logSampleDiagnostics(fromSockets.size, fromTables.size, merged.size)
    return merged
}

/** The remote ends of this process's connected sockets, obtained without reading procfs tables. */
private fun readOwnConnectedSocketPeers(): List<CoreSocketEndpoint> {
    val entries = File("/proc/self/fd").listFiles() ?: return emptyList()
    return entries.mapNotNull { entry ->
        val fd = entry.name.toIntOrNull() ?: return@mapNotNull null
        runCatching {
            ParcelFileDescriptor.fromFd(fd).use { descriptor ->
                val peer = Os.getpeername(descriptor.fileDescriptor) as? InetSocketAddress
                    ?: return@runCatching null
                val address = peer.address ?: return@runCatching null
                if (!isEstablishedOrDatagram(descriptor.fileDescriptor)) return@runCatching null
                CoreSocketEndpoint(
                    remoteAddress = address.unwrapIpv4Mapped(),
                    remotePort = peer.port,
                    inode = 0L,
                )
            }
        }.getOrNull()
    }
}

/**
 * Whether the socket completed its connection. A TCP socket must report TCP_ESTABLISHED; for a
 * datagram socket (a live proxy link such as QUIC) there is no connection state and the peer is
 * kept. Unknown states are kept as well so a hardened kernel cannot silence the feature.
 */
private fun isEstablishedOrDatagram(fd: FileDescriptor): Boolean {
    val state = runCatching {
        Os.getsockoptInt(fd, OsConstants.IPPROTO_TCP, TcpInfoOption)
    }.getOrNull() ?: return true
    return (state and 0xFF) == TcpStateEstablished
}

/** `getsockopt(TCP_INFO)`'s option number; the first byte of the struct is `tcpi_state`. */
private const val TcpInfoOption = 11
private const val TcpStateEstablished = 1

private fun InetAddress.unwrapIpv4Mapped(): InetAddress {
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

private fun readEstablishedSocketTables(): List<CoreSocketEndpoint> {
    val inodes = parseSocketInodes(readOwnSocketLinks())
    if (inodes.isEmpty()) return emptyList()
    return listOf("/proc/self/net/tcp" to false, "/proc/self/net/tcp6" to true)
        .flatMap { (path, ipv6) ->
            val content = runCatching { File(path).readText() }.getOrNull() ?: return@flatMap emptyList()
            parseProcNetSockets(content, ipv6)
        }
        .filter { endpoint -> endpoint.inode in inodes }
}

private fun readOwnSocketLinks(): String =
    File("/proc/self/fd").listFiles().orEmpty().mapNotNull { path ->
        runCatching { Files.readSymbolicLink(path.toPath()).toString() }.getOrNull()
    }.joinToString("\n")

private val loggedSocketSamples = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

private fun logSampleDiagnostics(socketCount: Int, tableCount: Int, mergedCount: Int) {
    val signature = "sockets=$socketCount tables=$tableCount merged=$mergedCount"
    if (!loggedSocketSamples.add(signature)) return
    runCatching { AndroidAppLogger.debug("VpnCoreSockets", "core socket sample $signature") }
}

/** Encodes an endpoint for the reply bundle; the inode is not needed by the caller. */
internal fun CoreSocketEndpoint.toReplyToken(): String =
    "${remoteAddress.hostAddress.orEmpty().substringBefore('%')}|$remotePort"

internal fun String.toCoreSocketEndpointOrNull(): CoreSocketEndpoint? {
    val address = substringBefore('|')
    val port = substringAfter('|').toIntOrNull() ?: return null
    if (address.isBlank() || port !in 1..65535) return null
    return runCatching { CoreSocketEndpoint(InetAddress.getByName(address), port, inode = 0L) }.getOrNull()
}
