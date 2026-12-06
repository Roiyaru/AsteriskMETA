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
    private fun socket(address: String, port: Int) =
        CoreSocketEndpoint(InetAddress.getByName(address), port, inode = 1L)

    @Test
    fun reportsTheFamilyOfTheLiveConnection() {
        val family = selectEntryFamily(
            entries = listOf(MihomoProxyEntry("example.com", 443)),
            sockets = listOf(socket("2606:4700:4700::1111", 443)),
        )
        assertEquals(AddressFamily.Ipv6, family)
    }

    @Test
    fun reportsNothingWithoutALiveConnection() {
        assertNull(
            selectEntryFamily(
                entries = listOf(MihomoProxyEntry("example.com", 443)),
                sockets = listOf(socket("1.1.1.1", 8443)),
            ),
        )
        assertNull(selectEntryFamily(listOf(MihomoProxyEntry("example.com", 443)), emptyList()))
    }

    @Test
    fun reportsNothingWhenLiveConnectionsDisagree() {
        assertNull(
            selectEntryFamily(
                entries = listOf(MihomoProxyEntry("example.com", 443)),
                sockets = listOf(socket("1.1.1.1", 443), socket("2606:4700:4700::1111", 443)),
            ),
        )
    }

    @Test
    fun matchesALiteralEntryAddress() {
        val entries = listOf(MihomoProxyEntry("203.0.113.7", 8443))
        assertEquals(
            AddressFamily.Ipv4,
            selectEntryFamily(entries, listOf(socket("203.0.113.7", 8443))),
        )
        assertNull(selectEntryFamily(entries, listOf(socket("198.51.100.9", 8443))))
    }

    @Test
    fun reportsNothingWithoutAnEntryPort() {
        assertNull(selectEntryFamily(listOf(MihomoProxyEntry("example.com")), listOf(socket("1.1.1.1", 443))))
    }
}
