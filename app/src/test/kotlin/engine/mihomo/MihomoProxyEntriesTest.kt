// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.mihomo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MihomoProxyEntriesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun entries(
        profile: Map<String, Any?>,
        nodeName: String,
        providerName: String? = null,
    ): List<MihomoProxyEntry> = profile.mihomoProxyEntries(
        nodeName = nodeName,
        providerName = providerName,
        dataDir = temp.root,
        rootRuntime = false,
        profileAgeSecretKey = "",
    )

    private fun inlineProvider(payload: List<Map<String, Any?>>, override: Any? = null): Map<String, Any?> {
        val provider = linkedMapOf<String, Any?>("type" to "inline", "payload" to payload)
        if (override != null) provider["override"] = override
        return provider
    }

    @Test
    fun matchesInlineProxiesByName() {
        val profile = mapOf<String, Any?>(
            "proxies" to listOf(mapOf("name" to "hk1", "server" to "203.0.113.7", "port" to 443)),
        )
        assertEquals(listOf(MihomoProxyEntry("203.0.113.7", 443)), entries(profile, "hk1"))
    }

    @Test
    fun replaysAdditionalPrefixAndSuffix() {
        val profile = mapOf<String, Any?>(
            "proxy-providers" to mapOf(
                "Car" to inlineProvider(
                    payload = listOf(mapOf("name" to "hk1", "server" to "203.0.113.7", "port" to 8443)),
                    override = mapOf("additional-prefix" to "[Car]", "additional-suffix" to "|x"),
                ),
            ),
        )
        assertEquals(
            listOf(MihomoProxyEntry("203.0.113.7", 8443)),
            entries(profile, "[Car]hk1|x", providerName = "Car"),
        )
    }

    @Test
    fun replaysOverrideWrittenAsAList() {
        val profile = mapOf<String, Any?>(
            "proxy-providers" to mapOf(
                "Car" to inlineProvider(
                    payload = listOf(mapOf("name" to "hk1", "server" to "203.0.113.7", "port" to 8443)),
                    override = listOf(
                        mapOf("udp" to true),
                        mapOf("additional-prefix" to "[Car]"),
                    ),
                ),
            ),
        )
        assertEquals(
            listOf(MihomoProxyEntry("203.0.113.7", 8443)),
            entries(profile, "[Car]hk1", providerName = "Car"),
        )
    }

    @Test
    fun replaysProxyNameRewrites() {
        val profile = mapOf<String, Any?>(
            "proxy-providers" to mapOf(
                "Car" to inlineProvider(
                    payload = listOf(mapOf("name" to "IPLC-42", "server" to "203.0.113.7", "port" to 443)),
                    override = mapOf(
                        "proxy-name" to listOf(mapOf("pattern" to "IPLC-(.*)", "target" to "iplc $1")),
                        "additional-prefix" to "[Car]",
                    ),
                ),
            ),
        )
        assertEquals(
            listOf(MihomoProxyEntry("203.0.113.7", 443)),
            entries(profile, "[Car]iplc 42", providerName = "Car"),
        )
    }

    @Test
    fun fallsBackToTheSoleProviderOwningTheName() {
        val profile = mapOf<String, Any?>(
            "proxy-providers" to mapOf(
                "Car" to inlineProvider(
                    payload = listOf(mapOf("name" to "hk1", "server" to "203.0.113.7", "port" to 443)),
                    override = mapOf("additional-prefix" to "[Car]"),
                ),
                "Other" to inlineProvider(
                    payload = listOf(mapOf("name" to "sg1", "server" to "203.0.113.8", "port" to 443)),
                ),
            ),
        )
        assertEquals(
            listOf(MihomoProxyEntry("203.0.113.7", 443)),
            entries(profile, "[Car]hk1", providerName = null),
        )
    }

    @Test
    fun refusesAnAmbiguousProviderMatch() {
        val profile = mapOf<String, Any?>(
            "proxy-providers" to mapOf(
                "A" to inlineProvider(
                    payload = listOf(mapOf("name" to "hk1", "server" to "203.0.113.7", "port" to 443)),
                ),
                "B" to inlineProvider(
                    payload = listOf(mapOf("name" to "hk1", "server" to "203.0.113.8", "port" to 443)),
                ),
            ),
        )
        assertTrue(entries(profile, "hk1", providerName = null).isEmpty())
    }

    @Test
    fun returnsNothingWhenTheProviderPayloadIsMissing() {
        val profile = mapOf<String, Any?>(
            "proxy-providers" to mapOf(
                "Car" to mapOf(
                    "type" to "http",
                    "url" to "https://example.com/sub",
                    "path" to "./providers/car.yaml",
                ),
            ),
        )
        assertTrue(entries(profile, "[Car]hk1", providerName = "Car").isEmpty())
    }

    @Test
    fun offersEveryLocationTheCoreMayWriteThePayloadTo() {
        // The core resolves ./providers/x.yaml against its home directory regardless of spelling.
        val declared = mapOf("type" to "http", "url" to "https://example.com/sub", "path" to "./providers/car.yaml")
            .providerFileCandidates(temp.root, MihomoProviderType.Proxy)
        assertTrue(declared.contains(java.io.File(temp.root, "providers/car.yaml")))
        assertTrue(declared.contains(java.io.File(temp.root, "providers/providers/car.yaml")))

        val bare = mapOf("type" to "http", "url" to "https://example.com/sub", "path" to "car2.yaml")
            .providerFileCandidates(temp.root, MihomoProviderType.Proxy)
        assertTrue(bare.contains(java.io.File(temp.root, "car2.yaml")))
        assertTrue(bare.contains(java.io.File(temp.root, "providers/car2.yaml")))

        // Without a declared path the file is the URL's MD5, in the home directory or under providers/.
        val urlOnly = mapOf("type" to "http", "url" to "https://example.com/sub")
            .providerFileCandidates(temp.root, MihomoProviderType.Proxy)
        assertTrue(urlOnly.any { file -> file.parentFile == temp.root && file.name.length == 32 })
        assertTrue(urlOnly.any { file -> file.parentFile == java.io.File(temp.root, "providers") && file.name.length == 32 })
        assertTrue(urlOnly.any { file -> file.parentFile?.name == "proxies" && file.name.length == 32 })
    }
}
