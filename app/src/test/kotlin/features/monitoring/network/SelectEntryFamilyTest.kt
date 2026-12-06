// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package features.monitoring.network

import engine.mihomo.MihomoProxyEntry
import engine.network.CoreSocketEndpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress

class SelectEntryFamilyTest {
    private fun socket(address: String, port: Int, inode: Long) =
        CoreSocketEndpoint(InetAddress.getByName(address), port, inode = inode)

    @Test
    fun reportsTheFamilyOfTheLiveConnection() {
        assertEquals(
            AddressFamily.Ipv4,
            selectEntryFamily(
                entries = listOf(MihomoProxyEntry("203.0.113.7", 443)),
                sockets = listOf(socket("203.0.113.7", 443, inode = 1)),
            ),
        )
        assertEquals(
            AddressFamily.Ipv6,
            selectEntryFamily(
                entries = listOf(MihomoProxyEntry("2001:db8::7", 443)),
                sockets = listOf(socket("2001:db8::7", 443, inode = 1)),
            ),
        )
    }

    @Test
    fun reportsNothingWithoutALiveConnection() {
        assertNull(
            selectEntryFamily(
                entries = listOf(MihomoProxyEntry("203.0.113.7", 443)),
                sockets = listOf(socket("203.0.113.7", 8443, inode = 1)),
            ),
        )
        assertNull(selectEntryFamily(listOf(MihomoProxyEntry("203.0.113.7", 443)), emptyList()))
    }

    @Test
    fun matchesOnlySocketsToTheEntryAddress() {
        assertNull(
            selectEntryFamily(
                entries = listOf(MihomoProxyEntry("203.0.113.7", 443)),
                sockets = listOf(socket("198.51.100.9", 443, inode = 1)),
            ),
        )
    }

    @Test
    fun reportsNothingForHostnamesWithoutCoreResolution() {
        // Hostnames are mapped to the core-resolved literal addresses before matching; nothing may
        // be attributed from the configured host alone.
        assertNull(
            selectEntryFamily(
                entries = listOf(MihomoProxyEntry("example.com", 443)),
                sockets = listOf(socket("203.0.113.7", 443, inode = 1)),
            ),
        )
    }

    @Test
    fun reportsTheFamilyCarryingMoreConnections() {
        assertEquals(
            AddressFamily.Ipv4,
            selectEntryFamily(
                entries = listOf(MihomoProxyEntry("203.0.113.7", 443), MihomoProxyEntry("2001:db8::7", 443)),
                sockets = listOf(
                    socket("203.0.113.7", 443, inode = 1),
                    socket("203.0.113.7", 443, inode = 2),
                    socket("2001:db8::7", 443, inode = 3),
                ),
            ),
        )
    }

    @Test
    fun reportsNothingWhenConnectionsSplitEvenly() {
        assertNull(
            selectEntryFamily(
                entries = listOf(MihomoProxyEntry("203.0.113.7", 443), MihomoProxyEntry("2001:db8::7", 443)),
                sockets = listOf(
                    socket("203.0.113.7", 443, inode = 1),
                    socket("2001:db8::7", 443, inode = 2),
                ),
            ),
        )
    }

    @Test
    fun reportsNothingWithoutAnEntryPort() {
        assertNull(selectEntryFamily(listOf(MihomoProxyEntry("203.0.113.7")), listOf(socket("203.0.113.7", 443, inode = 1))))
    }
}
