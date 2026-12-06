// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.mihomo

import engine.mihomo.binding.MihomoBridge
import features.logs.AndroidAppLogger
import org.snakeyaml.engine.v2.api.Dump
import org.snakeyaml.engine.v2.api.DumpSettings
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.common.FlowStyle
import java.io.File
import java.security.MessageDigest

internal data class MihomoProviderDeclaration(
    val name: String,
    val providerType: MihomoProviderType,
    val vehicleType: String,
    val sourceSummary: String,
    val declarationYaml: String,
    val rawSource: MihomoProviderRawSource,
    val ageSecretKey: String = "",
    val ruleMetadata: MihomoRuleProviderDeclarationMetadata? = null,
)

internal data class MihomoRuleProviderDeclarationMetadata(
    val behavior: String,
    val format: String,
    val tunBypassEligible: Boolean = false,
)

internal sealed interface MihomoProviderRawSource {
    data class Inline(val content: String) : MihomoProviderRawSource
    data class File(val candidates: List<java.io.File>) : MihomoProviderRawSource
    data object Missing : MihomoProviderRawSource
}

internal sealed interface MihomoProviderRawContent {
    val lastError: String

    data class Text(
        val content: String = "",
        override val lastError: String = "",
        val declarationOnly: Boolean = false,
        /** Format the text was read from, set to `mrs` when a binary rule set was decoded. */
        val sourceFormat: String = "",
        /** Size of the file behind the text; 0 when the content has no file. */
        val byteSize: Long = 0L,
    ) : MihomoProviderRawContent

    data class Binary(
        val byteSize: Long,
        val format: String,
        val ruleCount: Int? = null,
        override val lastError: String = "",
    ) : MihomoProviderRawContent
}

internal fun String.parseMihomoProviderDeclarations(
    dataDir: File,
    type: MihomoProviderType,
    rootRuntime: Boolean = false,
): List<MihomoProviderDeclaration> {
    val root = parseMihomoYamlRoot() ?: return emptyList()
    val providers = root[type.topLevelKey].asProviderMap()
    return providers.mapNotNull { (providerName, providerValue) ->
        val name = providerName.asProviderTextOrNull() ?: return@mapNotNull null
        val provider = providerValue as? Map<*, *> ?: return@mapNotNull null
        provider.toMihomoProviderDeclaration(name, type, dataDir, rootRuntime)
    }
}

internal fun String.hasMihomoProviders(): Boolean {
    val root = parseMihomoYamlRoot() ?: return false
    return MihomoProviderType.entries.any { type ->
        root[type.topLevelKey].asProviderMap().isNotEmpty()
    }
}

internal data class MihomoProxyEntry(
    val host: String,
    val port: Int? = null,
)

internal fun Map<String, Any?>.mihomoProxyEntries(
    nodeName: String,
    providerName: String?,
    dataDir: File,
    rootRuntime: Boolean,
    profileAgeSecretKey: String,
): List<MihomoProxyEntry> {
    val direct = providerMihomoProxyEntries(
        providerName = providerName,
        nodeName = nodeName,
        dataDir = dataDir,
        rootRuntime = rootRuntime,
        profileAgeSecretKey = profileAgeSecretKey,
    )
    if (direct.isNotEmpty()) return direct
    // The node id may carry an unresolved identity when the runtime snapshot could not attribute
    // the name to a provider. Attribute it by replaying every provider's naming pipeline instead,
    // and only accept the answer when exactly one provider owns the name.
    val matches = this["proxy-providers"].asProviderMap().keys
        .mapNotNull { key -> key as? String }
        .filter { name -> name != providerName }
        .mapNotNull { name ->
            providerMihomoProxyEntries(
                providerName = name,
                nodeName = nodeName,
                dataDir = dataDir,
                rootRuntime = rootRuntime,
                profileAgeSecretKey = profileAgeSecretKey,
            ).takeIf { entries -> entries.isNotEmpty() }
                ?.let { entries -> name to entries }
        }
    return matches.singleOrNull()?.second ?: emptyList()
}

private fun Map<String, Any?>.providerMihomoProxyEntries(
    providerName: String?,
    nodeName: String,
    dataDir: File,
    rootRuntime: Boolean,
    profileAgeSecretKey: String,
): List<MihomoProxyEntry> {
    if (providerName == null) return mihomoEntriesIn(this["proxies"], nodeName, ProviderNamePipeline.Identity)
    val provider = this["proxy-providers"].asProviderMap()[providerName]
        .asProviderMap().normalizedProviderMap()
    if (provider.isEmpty()) return emptyList()
    val rename = provider.providerNamePipeline()
    if (provider["type"] == "inline") return mihomoEntriesIn(provider["payload"], nodeName, rename)
    val root = dataDir.canonicalFile.toPath()
    val candidates = provider.providerFileCandidates(dataDir, MihomoProviderType.Proxy, rootRuntime)
        .map { it.canonicalFile }
    val file = candidates.firstOrNull { it.toPath().startsWith(root) && it.isFile }
    if (file == null) {
        logMissingProviderFile(providerName, candidates)
        return emptyList()
    }
    val key = provider["age-secret-key"].asProviderTextOrNull() ?: profileAgeSecretKey
    val content = MihomoBridge.decryptAge(file.readText(), key.takeIf(String::isNotBlank))
    val proxies = runCatching { content.loadMihomoProfileObject()?.get("proxies") }.getOrNull()
    return if (proxies != null) {
        mihomoEntriesIn(proxies, nodeName, rename)
    } else {
        listOfNotNull(content.mihomoProviderShareLinkEntry { name -> rename.apply(name) == nodeName })
    }
}

private val loggedMissingProviderFiles = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

private fun logMissingProviderFile(providerName: String, candidates: List<File>) {
    val signature = "$providerName:${candidates.joinToString("|") { it.path }}"
    if (!loggedMissingProviderFiles.add(signature)) return
    runCatching {
        AndroidAppLogger.debug(
            "MihomoProviderEntries",
            "provider=$providerName has no local payload; tried=${candidates.joinToString(",") { it.path }}",
        )
    }
}

/**
 * Replays the core's provider node renaming (proxy-name replacements, then additional-prefix and
 * additional-suffix) so file nodes can be matched by the name the core ended up showing.
 */
internal class ProviderNamePipeline(private val steps: List<Map<*, *>>) {
    fun apply(originalName: String): String {
        var name = originalName
        steps.forEach { step ->
            when (val rules = step["proxy-name"]) {
                is List<*> -> rules.forEach { rule -> name = rule.asProviderMap().applyProxyNameRule(name) }
                is Map<*, *> -> name = rules.applyProxyNameRule(name)
            }
            val prefix = step["additional-prefix"] as? String ?: ""
            val suffix = step["additional-suffix"] as? String ?: ""
            name = prefix + name + suffix
        }
        return name
    }

    companion object {
        val Identity = ProviderNamePipeline(emptyList())
    }
}

private fun Map<*, *>.applyProxyNameRule(name: String): String {
    val pattern = this["pattern"].asProviderTextOrNull() ?: return name
    val target = this["target"].asProviderTextOrNull() ?: return name
    return runCatching { Regex(pattern).replace(name, target) }.getOrDefault(name)
}

private fun Map<*, *>.providerNamePipeline(): ProviderNamePipeline {
    // Mihomo accepts override as one mapping; converter tools also emit lists applied in order.
    val steps = when (val override = this["override"]) {
        is List<*> -> override.mapNotNull { step -> step.asProviderMap().normalizedProviderMap() }
        else -> listOf(override.asProviderMap().normalizedProviderMap())
    }
    return ProviderNamePipeline(steps)
}

private fun mihomoEntriesIn(proxies: Any?, nodeName: String, rename: ProviderNamePipeline): List<MihomoProxyEntry> {
    val proxy = (proxies as? List<*>).orEmpty().asSequence()
        .map { it.asProviderMap().normalizedProviderMap() }
        .firstOrNull { mapping ->
            rename.apply(mapping["name"].asProviderTextOrNull().orEmpty()) == nodeName
        } ?: return emptyList()
    val peers = proxy["peers"] as? List<*>
    if (proxy["type"] == "wireguard" && !peers.isNullOrEmpty()) {
        return peers.mapNotNull { it.asProviderMap().toMihomoProxyEntry() }
            .distinctBy { entry -> entry.host to entry.port }
    }
    return listOfNotNull(proxy.toMihomoProxyEntry())
}

private fun Map<*, *>.toMihomoProxyEntry(): MihomoProxyEntry? {
    val host = this["server"].asProviderTextOrNull()
        ?.removeSurrounding("[", "]")
        ?.trim()
        ?.takeIf(String::isNotBlank)
        ?: return null
    val port = when (val value = this["port"]) {
        is Number -> value.toInt()
        is String -> value.trim().toIntOrNull()
        else -> null
    }?.takeIf { it in 1..65535 }
    return MihomoProxyEntry(host = host, port = port)
}

internal fun String.mihomoRemoteProviderFiles(
    dataDir: File,
    type: MihomoProviderType,
): List<File> {
    val root = parseMihomoYamlRoot() ?: return emptyList()
    return root[type.topLevelKey]
        .asProviderMap()
        .values
        .mapNotNull { providerValue ->
            val provider = providerValue as? Map<*, *> ?: return@mapNotNull null
            val normalizedProvider = provider.normalizedProviderMap()
            normalizedProvider["url"].asProviderTextOrNull() ?: return@mapNotNull null
            val path = normalizedProvider.cmfaProviderPath(type.cmfaPrefix) ?: return@mapNotNull null
            File(dataDir, "$CmfaProvidersDirectory/$path")
        }
        .distinctBy { file -> file.absolutePath }
}

internal fun Map<*, *>.normalizedProviderMap(): LinkedHashMap<String, Any?> {
    val normalized = linkedMapOf<String, Any?>()
    normalized.mergeProviderYamlValue(this["<<"])
    forEach { (key, value) ->
        val name = key as? String ?: return@forEach
        if (name == "<<") return@forEach
        normalized[name] = normalizeProviderYamlValue(value)
    }
    return normalized
}

internal fun Any?.asProviderTextOrNull(): String? {
    return (this as? String)?.trim()?.takeIf(String::isNotEmpty)
}

internal fun Any?.asProviderMap(): Map<*, *> {
    return this as? Map<*, *> ?: emptyMap<Any?, Any?>()
}

internal fun Map<*, *>.cmfaProviderPath(prefix: String): String? {
    val path = this["path"].asProviderTextOrNull()
    if (path != null) {
        return path.resolveAsCmfaProviderRoot()
    }
    val url = this["url"].asProviderTextOrNull() ?: return null
    return "$prefix/${url.md5Hex()}"
}

internal fun Map<*, *>.providerFileCandidates(
    dataDir: File,
    type: MihomoProviderType,
    rootRuntime: Boolean = false,
): List<File> {
    val runtimePath = this["path"].asProviderTextOrNull()
    if (rootRuntime && runtimePath?.startsWith("$MihomoRootProvidersDirectory/") == true) {
        return listOf(File(dataDir, runtimePath.resolveAsCmfaProviderRoot()))
    }
    return buildList {
        val declared = this@providerFileCandidates["path"].asProviderTextOrNull()?.resolveAsCmfaProviderRoot()
        if (declared != null) {
            // The core resolves a declared path against its home directory, whatever the
            // spelling (./providers/x.yaml, providers/x.yaml, x.yaml).
            add(File(dataDir, declared))
            add(File(dataDir, "$CmfaProvidersDirectory/$declared"))
        }
        this@providerFileCandidates.cmfaProviderPath(type.cmfaPrefix)?.let { cmfaPath ->
            add(File(dataDir, "$CmfaProvidersDirectory/$cmfaPath"))
        }
        // Without an explicit path the core stores the subscription under the URL's MD5 name.
        this@providerFileCandidates["url"].asProviderTextOrNull()?.let { url ->
            add(File(dataDir, url.md5Hex()))
            add(File(dataDir, "$CmfaProvidersDirectory/${url.md5Hex()}"))
        }
    }.distinctBy { file -> file.absolutePath }
}

internal fun normalizeProviderYamlValue(value: Any?): Any? {
    return when (value) {
        is Map<*, *> -> value.normalizedProviderMap()
        is List<*> -> value.map(::normalizeProviderYamlValue)
        else -> value
    }
}

private fun LinkedHashMap<String, Any?>.mergeProviderYamlValue(value: Any?) {
    when (value) {
        is Map<*, *> -> {
            value.normalizedProviderMap().forEach { (key, childValue) ->
                putIfAbsent(key, childValue)
            }
        }

        is List<*> -> {
            value.forEach { item -> mergeProviderYamlValue(item) }
        }
    }
}

private fun Map<*, *>.toMihomoProviderDeclaration(
    name: String,
    type: MihomoProviderType,
    dataDir: File,
    rootRuntime: Boolean,
): MihomoProviderDeclaration {
    val normalized = normalizedProviderMap()
    val vehicleType = normalized["type"].asProviderTextOrNull().orEmpty()
    val ageSecretKey = normalized["age-secret-key"].asProviderTextOrNull().orEmpty()
    val declarationYaml = mihomoProviderDeclarationYaml(type, name, normalized)
    val rawSource = when (vehicleType.lowercase()) {
        "inline" -> MihomoProviderRawSource.Inline(declarationYaml)
        "http", "file" -> MihomoProviderRawSource.File(providerFileCandidates(dataDir, type, rootRuntime))
        else -> MihomoProviderRawSource.Missing
    }
    val ruleMetadata = if (type == MihomoProviderType.Rule) {
        MihomoRuleProviderDeclarationMetadata(
            behavior = normalized["behavior"].asProviderTextOrNull()?.lowercase().orEmpty(),
            tunBypassEligible = name in usableMihomoTunBypassRuleSets(mapOf(name to normalized)),
            format = normalized["format"].asProviderTextOrNull()
                ?.lowercase()
                .orEmpty()
                .ifBlank { "yaml" },
        )
    } else {
        null
    }
    return MihomoProviderDeclaration(
        name = name,
        providerType = type,
        vehicleType = vehicleType.ifBlank { "unknown" },
        sourceSummary = providerSourceSummary(vehicleType, normalized),
        declarationYaml = declarationYaml,
        rawSource = rawSource,
        ageSecretKey = ageSecretKey,
        ruleMetadata = ruleMetadata,
    )
}

private fun providerSourceSummary(
    vehicleType: String,
    provider: Map<String, Any?>,
): String {
    return when (vehicleType.lowercase()) {
        "http" -> provider["url"].asProviderTextOrNull().orEmpty()
        "file" -> provider["path"].asProviderTextOrNull().orEmpty()
        "inline" -> "profile payload"
        else -> provider["path"].asProviderTextOrNull()
            ?: provider["url"].asProviderTextOrNull()
            ?: ""
    }
}

private fun mihomoProviderDeclarationYaml(
    type: MihomoProviderType,
    name: String,
    provider: Map<String, Any?>,
): String {
    return dumpProviderYaml(
        linkedMapOf(
            type.topLevelKey to linkedMapOf(
                name to provider,
            ),
        ),
    ).trimEnd()
}

private fun String.parseMihomoYamlRoot(): Map<*, *>? {
    val escaped = escapeSupplementaryYamlCodePoints()
    return runCatching {
        val parsed = Load(MihomoYamlLoadSettings).loadFromString(escaped.value)
        escaped.restoreParsedValue(parsed) as? Map<*, *>
    }.getOrNull()
}

private fun String.resolveAsCmfaProviderRoot(): String {
    val directories = split("/")
    val result = mutableListOf<String>()
    directories.forEach { directory ->
        when (directory) {
            "", "." -> Unit
            ".." -> if (result.isNotEmpty()) result.removeAt(result.lastIndex)
            else -> result.add(directory)
        }
    }
    return result.joinToString("/")
}

private fun String.md5Hex(): String {
    val bytes = MessageDigest.getInstance("MD5").digest(toByteArray(Charsets.UTF_8))
    return bytes.joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
}

private fun dumpProviderYaml(value: Any?): String {
    return Dump(ProviderYamlDumpSettings).dumpToString(value)
}

private val ProviderYamlDumpSettings = DumpSettings.builder()
    .setDefaultFlowStyle(FlowStyle.BLOCK)
    .build()

internal const val CmfaProvidersDirectory = "providers"
