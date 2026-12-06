// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package features.mihomo

import engine.mihomo.runtime.MihomoProxyNode
import engine.mihomo.runtime.MihomoProxyNodeId
import engine.mihomo.runtime.MihomoProxiesState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MihomoProxyListReducerTest {
    private fun proxiesWith(vararg nodes: MihomoProxyNode) = MihomoProxiesState(nodes = nodes.toList())

    @Test
    fun skipsLocalBuiltInOutbounds() {
        val direct = MihomoProxyNode(MihomoProxyNodeId("🟢 直连"), type = "Direct")
        val compatible = MihomoProxyNode(MihomoProxyNodeId("COMPATIBLE"), type = "Compatible")
        val reject = MihomoProxyNode(MihomoProxyNodeId("REJECT"), type = "Reject")
        val proxies = proxiesWith(direct, compatible, reject)
        assertTrue(isMihomoLocalBuiltinNode(proxies, direct.id))
        assertTrue(isMihomoLocalBuiltinNode(proxies, compatible.id))
        assertTrue(isMihomoLocalBuiltinNode(proxies, reject.id))
    }

    @Test
    fun keepsRemoteNodesDetectable() {
        val node = MihomoProxyNode(MihomoProxyNodeId("HK 1", providerName = "Car"), type = "SS")
        val proxies = proxiesWith(node)
        assertFalse(isMihomoLocalBuiltinNode(proxies, node.id))
        // Unknown ids fall through to extraction instead of being skipped.
        assertFalse(isMihomoLocalBuiltinNode(proxies, MihomoProxyNodeId("HK 2", providerName = "Car")))
    }
}
