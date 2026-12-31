package io.github.tanzhenglian.getav.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI
import java.util.Locale

@Serializable
data class OfficialDomain(
    val host: String,
    val label: String = ""
)

@Serializable
data class RawOfficialDomainEntry(
    val url: String = "",
    val host: String = "",
    val label: String = ""
)

enum class DomainSelectionMode {
    AUTO,
    MANUAL;

    companion object {
        fun fromStored(raw: String?): DomainSelectionMode {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
        }
    }
}

object SiteRules {
    const val bootstrapHost: String = "getav.live"
    val defaultDomains: List<String> = listOf(bootstrapHost)
    const val defaultHost: String = bootstrapHost
    const val directoryPageUrl: String = "https://getav.info/zh/"
    const val directoryPageHost: String = "getav.info"

    fun normalizeHost(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        if (uri.rawUserInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        val rawHost = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (rawHost.isEmpty() || rawHost.length > 253) return null
        val host = if (rawHost.endsWith(".")) rawHost.dropLast(1) else rawHost
        val labels = host.split('.')
        if (labels.size < 2) return null
        for (label in labels) {
            if (label.isEmpty() || label.length > 63) return null
            if (label.startsWith("-") || label.endsWith("-")) return null
            val validChars = label.all { ch ->
                ch.code < 128 && (ch.isLetterOrDigit() || ch == '-')
            }
            if (!validChars) return null
        }
        val tld = labels.last()
        if (tld.length < 2 || tld.none { it.isLetter() }) return null
        return host
    }

    /**
     * 解析从发布页 Official domains 区域提取出的官方入口，保留发布页原始顺序并去重。
     * 不写死具体域名，也不按字母重排。
     */
    fun parseOfficialDomains(rawEntries: List<RawOfficialDomainEntry>): List<OfficialDomain> {
        val result = mutableListOf<OfficialDomain>()
        val seen = LinkedHashSet<String>()
        for (entry in rawEntries) {
            val host = normalizeHost(entry.url.ifBlank { entry.host }) ?: continue
            if (canonicalDomainRoot(host) == directoryPageHost) continue
            if (!seen.add(host)) continue
            val cleanLabel = entry.label.trim().take(16)
            result.add(OfficialDomain(host = host, label = cleanLabel))
        }
        return result
    }

    fun canonicalDomainRoot(domain: String): String {
        val lower = domain.lowercase(Locale.ROOT)
        if (lower.startsWith("www.")) {
            val apex = lower.removePrefix("www.")
            if (apex.contains('.')) return apex
        }
        return lower
    }

    fun matchesHost(rawUrl: String, domain: String): Boolean {
        val host = runCatching { URI(rawUrl).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return false
        val root = canonicalDomainRoot(domain)
        return host == root || host.endsWith(".$root")
    }

    fun rewritingToActiveHost(rawUrl: String, activeHost: String): String {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return rawUrl
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return rawUrl
        if (scheme != "https") return rawUrl
        if (matchesHost(rawUrl, activeHost)) return rawUrl
        return runCatching {
            URI(
                uri.scheme,
                uri.userInfo,
                activeHost,
                uri.port,
                uri.path,
                uri.query,
                uri.fragment
            ).toASCIIString()
        }.getOrDefault(rawUrl)
    }

    fun allows(rawUrl: String, allowedHosts: List<String>): Boolean {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
        if (uri.scheme?.lowercase(Locale.ROOT) != "https") return false
        return allowedHosts.any { matchesHost(rawUrl, it) }
    }

    fun isMainSiteHost(rawUrl: String, allowedHosts: List<String>): Boolean {
        return allowedHosts.any { matchesHost(rawUrl, it) }
    }

    fun origin(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return ""
        val host = uri.host?.lowercase(Locale.ROOT) ?: return ""
        val port = uri.port
        val omitPort = port == -1 || (scheme == "https" && port == 443) || (scheme == "http" && port == 80)
        return if (omitPort) "$scheme://$host" else "$scheme://$host:$port"
    }
}

sealed class DomainAddResult {
    data class Added(val host: String) : DomainAddResult()
    data class Duplicate(val host: String) : DomainAddResult()
    data object Invalid : DomainAddResult()
}

sealed class DomainRemoveResult {
    data object Removed : DomainRemoveResult()
    data object BlockedActiveManual : DomainRemoveResult()
    data object NotFound : DomainRemoveResult()
}

@Serializable
data class SiteSnapshotState(
    val activeHost: String = SiteRules.bootstrapHost,
    val selectionMode: DomainSelectionMode = DomainSelectionMode.AUTO,
    val officialDomains: List<OfficialDomain> = emptyList(),
    val customDomains: List<String> = emptyList()
)

/**
 * 线程安全的域名配置状态机，支持 JVM 单测直接实例化验证并发与升级兼容场景。
 */
class DomainStore(
    initial: SiteSnapshotState = SiteSnapshotState(),
    private val onPersist: (SiteSnapshotState) -> Unit = {}
) {
    private val lock = Any()

    @Volatile
    private var _state: SiteSnapshotState = sanitize(initial)

    @Volatile
    private var _generation: Long = 0L

    private val _stateFlow = MutableStateFlow(_state)
    val stateFlow: StateFlow<SiteSnapshotState> = _stateFlow.asStateFlow()

    val state: SiteSnapshotState get() = _state
    val generation: Long get() = _generation

    val activeHost: String get() = _state.activeHost
    val selectionMode: DomainSelectionMode get() = _state.selectionMode
    val officialDomains: List<OfficialDomain> get() = _state.officialDomains
    val customDomains: List<String> get() = _state.customDomains

    val allKnownHosts: List<String>
        get() {
            val s = _state
            val set = LinkedHashSet<String>()
            set.add(s.activeHost)
            s.officialDomains.forEach { set.add(it.host) }
            s.customDomains.forEach { set.add(it) }
            return set.toList()
        }

    fun selectManual(rawHost: String): Boolean {
        val host = SiteRules.normalizeHost(rawHost) ?: return false
        synchronized(lock) {
            val cur = _state
            val known = cur.officialDomains.any { it.host == host } ||
                host in cur.customDomains ||
                host == cur.activeHost
            val nextCustom = if (!known) cur.customDomains + host else cur.customDomains
            _generation++
            updateLocked(
                cur.copy(
                    activeHost = host,
                    selectionMode = DomainSelectionMode.MANUAL,
                    customDomains = nextCustom
                )
            )
            return true
        }
    }

    fun enableAutoMode(): Long {
        synchronized(lock) {
            _generation++
            val cur = _state
            if (cur.selectionMode != DomainSelectionMode.AUTO) {
                updateLocked(cur.copy(selectionMode = DomainSelectionMode.AUTO))
            }
            return _generation
        }
    }

    fun updateOfficialDomains(rawEntries: List<OfficialDomain>): List<OfficialDomain> {
        val normalized = mutableListOf<OfficialDomain>()
        val seen = LinkedHashSet<String>()
        for (item in rawEntries) {
            val host = SiteRules.normalizeHost(item.host) ?: continue
            if (SiteRules.canonicalDomainRoot(host) == SiteRules.directoryPageHost) continue
            if (!seen.add(host)) continue
            normalized.add(OfficialDomain(host = host, label = item.label.trim().take(16)))
        }
        if (normalized.isEmpty()) return _state.officialDomains

        synchronized(lock) {
            val cur = _state
            // 刷新官方列表时：保留所有自定义地址，保留用户当前已选地址（即使官方移除了该地址）
            updateLocked(cur.copy(officialDomains = normalized))
            return normalized
        }
    }

    /**
     * 仅当仍处于 AUTO 模式且测速代际未过期时才应用自动选出的最快地址。
     */
    fun applyAutoSelectedHost(rawHost: String, expectedGeneration: Long): Boolean {
        val host = SiteRules.normalizeHost(rawHost) ?: return false
        synchronized(lock) {
            val cur = _state
            if (cur.selectionMode != DomainSelectionMode.AUTO) return false
            if (_generation != expectedGeneration) return false
            if (cur.activeHost == host) return true
            updateLocked(cur.copy(activeHost = host))
            return true
        }
    }

    fun addCustomDomain(raw: String): DomainAddResult {
        val host = SiteRules.normalizeHost(raw) ?: return DomainAddResult.Invalid
        synchronized(lock) {
            val cur = _state
            if (host in cur.customDomains) return DomainAddResult.Duplicate(host)
            // 仅添加自定义地址时保持原选择模式不变
            updateLocked(cur.copy(customDomains = cur.customDomains + host))
            return DomainAddResult.Added(host)
        }
    }

    fun removeCustomDomain(rawHost: String): DomainRemoveResult {
        val host = SiteRules.normalizeHost(rawHost) ?: return DomainRemoveResult.NotFound
        synchronized(lock) {
            val cur = _state
            if (host !in cur.customDomains) return DomainRemoveResult.NotFound
            val inOfficial = cur.officialDomains.any { it.host == host }
            if (cur.activeHost == host && cur.selectionMode == DomainSelectionMode.MANUAL && !inOfficial) {
                return DomainRemoveResult.BlockedActiveManual
            }
            val nextCustom = cur.customDomains.filterNot { it == host }
            val nextActive = if (cur.activeHost == host && !inOfficial) {
                cur.officialDomains.firstOrNull()?.host
                    ?: nextCustom.firstOrNull()
                    ?: SiteRules.bootstrapHost
            } else {
                cur.activeHost
            }
            updateLocked(cur.copy(activeHost = nextActive, customDomains = nextCustom))
            return DomainRemoveResult.Removed
        }
    }

    private fun updateLocked(next: SiteSnapshotState) {
        val clean = sanitize(next)
        _state = clean
        _stateFlow.value = clean
        onPersist(clean)
    }

    companion object {
        private fun sanitize(input: SiteSnapshotState): SiteSnapshotState {
            val official = mutableListOf<OfficialDomain>()
            val seenOfficial = LinkedHashSet<String>()
            for (item in input.officialDomains) {
                val h = SiteRules.normalizeHost(item.host) ?: continue
                if (seenOfficial.add(h)) {
                    official.add(OfficialDomain(host = h, label = item.label.trim().take(16)))
                }
            }
            val custom = LinkedHashSet<String>()
            for (raw in input.customDomains) {
                SiteRules.normalizeHost(raw)?.let { custom.add(it) }
            }
            val active = SiteRules.normalizeHost(input.activeHost)
                ?: official.firstOrNull()?.host
                ?: custom.firstOrNull()
                ?: SiteRules.bootstrapHost
            return SiteSnapshotState(
                activeHost = active,
                selectionMode = input.selectionMode,
                officialDomains = official,
                customDomains = custom.toList()
            )
        }

        /**
         * 旧版本升级兼容迁移：保留旧版 activeHost 与自定义域名列表，按确认策略初始化为 AUTO。
         */
        fun migrateLegacy(
            legacyActiveHost: String?,
            legacyDomains: List<String>,
            storedSelectionMode: String?,
            storedOfficial: List<OfficialDomain>?,
            storedCustom: List<String>?
        ): SiteSnapshotState {
            val hasNewFormat = storedSelectionMode != null || storedOfficial != null || storedCustom != null
            if (hasNewFormat) {
                return sanitize(
                    SiteSnapshotState(
                        activeHost = legacyActiveHost ?: SiteRules.bootstrapHost,
                        selectionMode = DomainSelectionMode.fromStored(storedSelectionMode),
                        officialDomains = storedOfficial.orEmpty(),
                        customDomains = storedCustom.orEmpty()
                    )
                )
            }
            val normalizedLegacy = legacyDomains.mapNotNull { SiteRules.normalizeHost(it) }.distinct()
            val active = legacyActiveHost?.let { SiteRules.normalizeHost(it) }
                ?: normalizedLegacy.firstOrNull()
                ?: SiteRules.bootstrapHost
            val customMigrated = normalizedLegacy.filterNot { it == SiteRules.bootstrapHost }
            return sanitize(
                SiteSnapshotState(
                    activeHost = active,
                    selectionMode = DomainSelectionMode.AUTO,
                    officialDomains = emptyList(),
                    customDomains = customMigrated
                )
            )
        }
    }
}

object Site {
    private const val PREFS_NAME = "getav_site_settings"
    private const val KEY_DOMAINS = "site.domains"
    private const val KEY_ACTIVE_HOST = "site.activeHost"
    private const val KEY_SELECTION_MODE = "site.selectionMode"
    private const val KEY_OFFICIAL_DOMAINS = "site.officialDomains"
    private const val KEY_CUSTOM_DOMAINS = "site.customDomains"

    private val initLock = Any()
    private val json = Json { ignoreUnknownKeys = true }
    private var prefs: SharedPreferences? = null

    private var store: DomainStore = DomainStore()

    private val _activeHostFlow = MutableStateFlow(store.activeHost)
    val activeHostFlow: StateFlow<String> = _activeHostFlow.asStateFlow()

    private val _selectionModeFlow = MutableStateFlow(store.selectionMode)
    val selectionModeFlow: StateFlow<DomainSelectionMode> = _selectionModeFlow.asStateFlow()

    private val _officialDomainsFlow = MutableStateFlow(store.officialDomains)
    val officialDomainsFlow: StateFlow<List<OfficialDomain>> = _officialDomainsFlow.asStateFlow()

    private val _customDomainsFlow = MutableStateFlow(store.customDomains)
    val customDomainsFlow: StateFlow<List<String>> = _customDomainsFlow.asStateFlow()

    private val _domainsFlow = MutableStateFlow(store.allKnownHosts)
    val domainsFlow: StateFlow<List<String>> = _domainsFlow.asStateFlow()

    fun init(context: Context) {
        synchronized(initLock) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp

            val legacyDomains = sp.getString(KEY_DOMAINS, null)?.let { raw ->
                runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull()
            }.orEmpty()
            val legacyActive = sp.getString(KEY_ACTIVE_HOST, null)
            val storedMode = sp.getString(KEY_SELECTION_MODE, null)
            val storedOfficial = sp.getString(KEY_OFFICIAL_DOMAINS, null)?.let { raw ->
                runCatching { json.decodeFromString<List<OfficialDomain>>(raw) }.getOrNull()
            }
            val storedCustom = sp.getString(KEY_CUSTOM_DOMAINS, null)?.let { raw ->
                runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull()
            }

            val migrated = DomainStore.migrateLegacy(
                legacyActiveHost = legacyActive,
                legacyDomains = legacyDomains,
                storedSelectionMode = storedMode,
                storedOfficial = storedOfficial,
                storedCustom = storedCustom
            )

            store = DomainStore(initial = migrated) { next ->
                syncFlows(next)
                persist(sp, next)
            }
            syncFlows(store.state)
            if (storedMode == null) {
                persist(sp, store.state)
            }
        }
    }

    private fun syncFlows(state: SiteSnapshotState) {
        _activeHostFlow.value = state.activeHost
        _selectionModeFlow.value = state.selectionMode
        _officialDomainsFlow.value = state.officialDomains
        _customDomainsFlow.value = state.customDomains
        val all = LinkedHashSet<String>()
        all.add(state.activeHost)
        state.officialDomains.forEach { all.add(it.host) }
        state.customDomains.forEach { all.add(it) }
        _domainsFlow.value = all.toList()
    }

    private fun persist(sp: SharedPreferences, state: SiteSnapshotState) {
        val compatDomains = LinkedHashSet<String>().apply {
            add(state.activeHost)
            state.officialDomains.forEach { add(it.host) }
            state.customDomains.forEach { add(it) }
        }.toList()
        sp.edit()
            .putString(KEY_ACTIVE_HOST, state.activeHost)
            .putString(KEY_DOMAINS, json.encodeToString(compatDomains))
            .putString(KEY_SELECTION_MODE, state.selectionMode.name)
            .putString(KEY_OFFICIAL_DOMAINS, json.encodeToString(state.officialDomains))
            .putString(KEY_CUSTOM_DOMAINS, json.encodeToString(state.customDomains))
            .apply()
    }

    val activeHost: String get() = store.activeHost
    val selectionMode: DomainSelectionMode get() = store.selectionMode
    val selectionGeneration: Long get() = store.generation
    val officialDomains: List<OfficialDomain> get() = store.officialDomains
    val customDomains: List<String> get() = store.customDomains
    val domains: List<String> get() = store.allKnownHosts
    val allowedHosts: List<String> get() = store.allKnownHosts

    val homeUrl: String
        get() = "https://$activeHost/zh"

    fun matchesHost(rawUrl: String, domain: String = activeHost): Boolean =
        SiteRules.matchesHost(rawUrl, domain)

    fun rewritingToActiveHost(rawUrl: String): String =
        SiteRules.rewritingToActiveHost(rawUrl, activeHost)

    fun allows(rawUrl: String): Boolean =
        SiteRules.allows(rawUrl, allowedHosts)

    fun isMainSiteHost(rawUrl: String): Boolean =
        SiteRules.isMainSiteHost(rawUrl, allowedHosts)

    fun selectManual(host: String): Boolean = store.selectManual(host)

    fun enableAutoMode(): Long = store.enableAutoMode()

    fun updateOfficialDomains(domains: List<OfficialDomain>): List<OfficialDomain> =
        store.updateOfficialDomains(domains)

    fun applyAutoSelectedHost(host: String, expectedGeneration: Long): Boolean =
        store.applyAutoSelectedHost(host, expectedGeneration)

    fun addCustom(raw: String): DomainAddResult = store.addCustomDomain(raw)

    fun removeCustom(host: String): DomainRemoveResult = store.removeCustomDomain(host)
}
