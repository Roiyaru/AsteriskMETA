// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class CoreSocketsTest {
    @Test
    fun readsEstablishedIpv4Connections() {
        val table = """
              sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
               0: 0100007F:1F90 0100007F:C1A2 01 00000000:00000000 00:00000000 00000000  1000        0 12345 1 0000000000000000 20 4 30 10 -1
               1: 0100007F:1F90 0200007F:C1A3 01 00000000:00000000 00:00000000 00000000  1000        0 12346 1 0000000000000000 20 4 30 10 -1
        """.trimIndent()
        val sockets = parseProcNetSockets(table, ipv6 = false)
        assertEquals(2, sockets.size)
        assertEquals(InetAddress.getByName("127.0.0.1"), sockets[0].remoteAddress)
        assertEquals(49570, sockets[0].remotePort)
        assertEquals(12345L, sockets[0].inode)
        assertEquals(InetAddress.getByName("127.0.0.2"), sockets[1].remoteAddress)
    }

    @Test
    fun skipsConnectionsThatAreNotEstablished() {
        val table = """
              sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
               0: 0100007F:1F90 0100007F:C1A2 0A 00000000:00000000 00:00000000 00000000  1000        0 12345 1
               1: 0100007F:1F90 0100007F:C1A3 01 00000000:00000000 00:00000000 00000000  1000        0 12346 1
        """.trimIndent()
        val sockets = parseProcNetSockets(table, ipv6 = false)
        assertEquals(1, sockets.size)
        assertEquals(12346L, sockets.single().inode)
    }

    @Test
    fun readsIpv6Addresses() {
        val table = """
              sl  local_address                         remote_address                        st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
               0: 00000000000000000000000001000000:1F90 00000000000000000000000001000000:C1A2 01 00000000:00000000 00:00000000 00000000  1000        0 777 1
        """.trimIndent()
        val sockets = parseProcNetSockets(table, ipv6 = true)
        assertEquals(InetAddress.getByName("::1"), sockets.single().remoteAddress)
        assertEquals(49570, sockets.single().remotePort)
        assertEquals(777L, sockets.single().inode)
    }

    @Test
    fun ignoresRowsOfTheOtherFamilyAndTheHeader() {
        val ipv6Row = "  0: 00000000000000000000000001000000:1F90 00000000000000000000000001000000:C1A2 01 0 0 0 0 0 0 777 1"
        assertTrue(parseProcNetSockets(ipv6Row, ipv6 = false).isEmpty())
        assertEquals(emptyList<CoreSocketEndpoint>(), parseProcNetSockets("  sl  local_address", ipv6 = false))
    }

    @Test
    fun unwrapsIpv4MappedPeersReportedOnDualStackSockets() {
        // A dual-stack socket shows an IPv4 peer as ::ffff:a.b.c.d in the tcp6/udp6 table; the
        // decoded endpoint must compare equal to the IPv4 literal the entry resolution produces.
        val table = """
              sl  local_address                         remote_address                        st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
               0: 00000000000000000000000001000000:1F90 0000000000000000FFFF00000100007F:C1A2 01 00000000:00000000 00:00000000 00000000  1000        0 777 1
        """.trimIndent()
        val sockets = parseProcNetSockets(table, ipv6 = true)
        assertEquals(InetAddress.getByName("127.0.0.1"), sockets.single().remoteAddress)
    }

    @Test
    fun readsSocketInodesFromFdListings() {
        val listing = """
            lrwx------ 1 u0_a123 u0_a123 64 2026-12-06 10:00 0 -> /dev/null
            lrwx------ 1 u0_a123 u0_a123 64 2026-12-06 10:00 5 -> socket:[4242]
            lrwx------ 1 u0_a123 u0_a123 64 2026-12-06 10:00 7 -> socket:[99173]
        """.trimIndent()
        assertEquals(setOf(4242L, 99173L), parseSocketInodes(listing))
    }
}
