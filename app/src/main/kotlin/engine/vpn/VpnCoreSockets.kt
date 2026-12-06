// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.vpn

import android.content.Context
import engine.network.CoreSocketEndpoint
import engine.network.parseProcNetSockets
import engine.network.parseSocketInodes
import java.io.File
import java.net.InetAddress
import java.nio.file.Files

/** Established connections of the `:service` process, which hosts the VPN core. */
internal fun sampleCurrentProcessCoreSockets(): List<CoreSocketEndpoint> {
    val inodes = parseSocketInodes(readOwnSocketLinks())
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

/** Encodes an endpoint for the reply bundle; the inode is not needed by the caller. */
internal fun CoreSocketEndpoint.toReplyToken(): String =
    "${remoteAddress.hostAddress.orEmpty().substringBefore('%')}|$remotePort"

internal fun String.toCoreSocketEndpointOrNull(): CoreSocketEndpoint? {
    val address = substringBefore('|')
    val port = substringAfter('|').toIntOrNull() ?: return null
    if (address.isBlank() || port !in 1..65535) return null
    return runCatching { CoreSocketEndpoint(InetAddress.getByName(address), port, inode = 0L) }.getOrNull()
}
