package io.github.tanzhenglian.getav.android

import io.github.tanzhenglian.getav.android.data.DomainAddResult
import io.github.tanzhenglian.getav.android.data.DomainRemoveResult
import io.github.tanzhenglian.getav.android.data.DomainSelectionMode
import io.github.tanzhenglian.getav.android.data.DomainStore
import io.github.tanzhenglian.getav.android.data.OfficialDomain
import io.github.tanzhenglian.getav.android.data.RawOfficialDomainEntry
import io.github.tanzhenglian.getav.android.data.SiteRules
import io.github.tanzhenglian.getav.android.data.SiteSnapshotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteConfigTest {

    @Test
    fun normalizeHost_acceptsBareAndFullUrls() {
        assertEquals("getav.live", SiteRules.normalizeHost("getav.live"))
        assertEquals("getav.live", SiteRules.normalizeHost("https://GetAV.LIVE/zh/latest"))
        assertEquals("www.getav.live", SiteRules.normalizeHost("http://www.getav.live/"))
        assertEquals("mirror.getav.live", SiteRules.normalizeHost("  mirror.getav.live.  "))
    }

    @Test
    fun normalizeHost_rejectsInvalidInputs() {
        assertNull(SiteRules.normalizeHost(""))
        assertNull(SiteRules.normalizeHost("localhost"))
        assertNull(SiteRules.normalizeHost("https://user:pass@getav.live"))
        assertNull(SiteRules.normalizeHost("https://getav.live:8080"))
        assertNull(SiteRules.normalizeHost("-bad.com"))
        assertNull(SiteRules.normalizeHost("getav.123"))
    }

    @Test
    fun matchesHost_handlesApexAndSubdomains() {
        assertTrue(SiteRules.matchesHost("https://getav.live/zh/videos/dldss-604", "getav.live"))
        assertTrue(SiteRules.matchesHost("https://www.getav.live/zh/videos/dldss-604", "getav.live"))
        assertTrue(SiteRules.matchesHost("https://getav.live/zh/videos/dldss-604", "www.getav.live"))
        assertFalse(SiteRules.matchesHost("https://evilgetav.live/zh", "getav.live"))
    }

    @Test
    fun rewritingToActiveHost_updatesLegacyHttpsDomainOnly() {
        assertEquals(
            "https://new.getav.live/zh/videos/dldss-604?sort=views",
            SiteRules.rewritingToActiveHost("https://getav.live/zh/videos/dldss-604?sort=views", "new.getav.live")
        )
        assertEquals(
            "https://www.getav.live/zh/videos/dldss-604",
            SiteRules.rewritingToActiveHost("https://www.getav.live/zh/videos/dldss-604", "getav.live")
        )
        assertEquals(
            "http://getav.live/zh/videos/dldss-604",
            SiteRules.rewritingToActiveHost("http://getav.live/zh/videos/dldss-604", "new.getav.live")
        )
    }

    @Test
    fun allows_requiresHttpsAndAllowedHost() {
        val hosts = listOf("getav.live", "mirror.getav.live")
        assertTrue(SiteRules.allows("https://getav.live/zh", hosts))
        assertTrue(SiteRules.allows("https://sub.mirror.getav.live/zh", hosts))
        assertFalse(SiteRules.allows("http://getav.live/zh", hosts))
        assertFalse(SiteRules.allows("https://example.com/zh", hosts))
    }

    // D01: 解析官方发布页 5 个样本域名并保持原始顺序与标签
    @Test
    fun parseOfficialDomains_preservesOfficialOrderAndLabels() {
        val parsed = SiteRules.parseOfficialDomains(
            listOf(
                RawOfficialDomainEntry(url = "https://getav.net/zh", label = "主站"),
                RawOfficialDomainEntry(url = "https://getav.me/zh", label = "备用"),
                RawOfficialDomainEntry(url = "https://getav.live/zh", label = "备用"),
                RawOfficialDomainEntry(url = "https://getav.co/zh", label = "备用"),
                RawOfficialDomainEntry(url = "https://getav.ws/zh", label = "备用")
            )
        )
        assertEquals(
            listOf(
                OfficialDomain("getav.net", "主站"),
                OfficialDomain("getav.me", "备用"),
                OfficialDomain("getav.live", "备用"),
                OfficialDomain("getav.co", "备用"),
                OfficialDomain("getav.ws", "备用")
            ),
            parsed
        )
    }

    // D04: 过滤发布页自身域名、重复项及无效链接
    @Test
    fun parseOfficialDomains_ignoresDirectoryHostAndInvalidUrls() {
        val parsed = SiteRules.parseOfficialDomains(
            listOf(
                RawOfficialDomainEntry(url = "https://getav.info/zh/", label = "发布页"),
                RawOfficialDomainEntry(url = "https://www.getav.info/", label = "发布页"),
                RawOfficialDomainEntry(url = "javascript:void(0)", label = "无效"),
                RawOfficialDomainEntry(url = "https://getav.net/zh", label = "主站"),
                RawOfficialDomainEntry(url = "https://GETAV.NET/en", label = "重复"),
                RawOfficialDomainEntry(url = "https://getav.xyz/zh", label = "备用")
            )
        )
        assertEquals(
            listOf(
                OfficialDomain("getav.net", "主站"),
                OfficialDomain("getav.xyz", "备用")
            ),
            parsed
        )
    }

    // D02 & D03 & D13: 动态新增/下线官方域名，空结果不覆盖原有列表
    @Test
    fun domainStore_updatesOfficialListDynamicallyAndRejectsEmptyOverwrite() {
        val store = DomainStore()
        val initial = listOf(
            OfficialDomain("getav.net", "主站"),
            OfficialDomain("getav.live", "备用")
        )
        store.updateOfficialDomains(initial)
        assertEquals(listOf("getav.net", "getav.live"), store.officialDomains.map { it.host })

        // D02: 新增动态域名
        store.updateOfficialDomains(initial + OfficialDomain("getav.xyz", "备用"))
        assertEquals(listOf("getav.net", "getav.live", "getav.xyz"), store.officialDomains.map { it.host })

        // D03: 官方下线旧域名
        store.updateOfficialDomains(listOf(OfficialDomain("getav.net", "主站"), OfficialDomain("getav.xyz", "备用")))
        assertEquals(listOf("getav.net", "getav.xyz"), store.officialDomains.map { it.host })

        // D13: 空/解析失败不覆盖原官方列表
        store.updateOfficialDomains(emptyList())
        assertEquals(listOf("getav.net", "getav.xyz"), store.officialDomains.map { it.host })
    }

    // D07 & D10: 手动选择持久化，且点击当前自动选中域名也进入 MANUAL
    @Test
    fun domainStore_manualSelectLocksAndPersistsAcrossRestart() {
        var persisted: SiteSnapshotState? = null
        val store = DomainStore(
            initial = SiteSnapshotState(
                activeHost = "getav.ws",
                selectionMode = DomainSelectionMode.AUTO,
                officialDomains = listOf(OfficialDomain("getav.net", "主站"), OfficialDomain("getav.ws", "备用"))
            ),
            onPersist = { persisted = it }
        )

        // D10: 点击当前已经处于激活态的自动域名，也会切换为 MANUAL
        assertTrue(store.selectManual("getav.ws"))
        assertEquals(DomainSelectionMode.MANUAL, store.selectionMode)
        assertEquals("getav.ws", store.activeHost)

        // D07: 模拟冷启动重建，持久化状态保留 MANUAL 与 activeHost
        val restored = DomainStore(initial = persisted!!)
        assertEquals(DomainSelectionMode.MANUAL, restored.selectionMode)
        assertEquals("getav.ws", restored.activeHost)
    }

    // D11 & D12: 刷新官方列表不丢自定义域名，且官方下线当前手动域名时不强切
    @Test
    fun domainStore_refreshOfficialPreservesCustomAndActiveManualHost() {
        val store = DomainStore(
            initial = SiteSnapshotState(
                activeHost = "getav.live",
                selectionMode = DomainSelectionMode.AUTO,
                officialDomains = listOf(OfficialDomain("getav.net", "主站"), OfficialDomain("getav.live", "备用"))
            )
        )
        assertEquals(DomainAddResult.Added("my.custom.example"), store.addCustomDomain("https://my.custom.example/zh"))
        assertEquals(DomainSelectionMode.AUTO, store.selectionMode)

        store.selectManual("getav.live")
        assertEquals(DomainSelectionMode.MANUAL, store.selectionMode)

        // 官方下线 getav.live，换成了 getav.co
        store.updateOfficialDomains(listOf(OfficialDomain("getav.net", "主站"), OfficialDomain("getav.co", "备用")))
        assertEquals(listOf("my.custom.example"), store.customDomains)
        assertEquals("getav.live", store.activeHost)
        assertEquals(DomainSelectionMode.MANUAL, store.selectionMode)
        assertTrue("getav.live" in store.allKnownHosts)
    }

    // D09 & D14: 代际防并发回写；重新开启 AUTO 后允许切到最快可用地址
    @Test
    fun domainStore_applyAutoSelectedHostRespectsModeAndGeneration() {
        val store = DomainStore(
            initial = SiteSnapshotState(
                activeHost = "getav.live",
                selectionMode = DomainSelectionMode.AUTO,
                officialDomains = listOf(OfficialDomain("getav.net", "主站"), OfficialDomain("getav.ws", "备用"))
            )
        )
        val genBeforeManual = store.generation

        // 用户手动切走 -> 代际递增且进入 MANUAL
        store.selectManual("getav.net")
        assertFalse(store.applyAutoSelectedHost("getav.ws", expectedGeneration = genBeforeManual))
        assertEquals("getav.net", store.activeHost)
        assertEquals(DomainSelectionMode.MANUAL, store.selectionMode)

        // D14: 重新开启 AUTO -> 获得新代际
        val newGen = store.enableAutoMode()
        assertFalse(store.applyAutoSelectedHost("getav.ws", expectedGeneration = genBeforeManual))
        assertTrue(store.applyAutoSelectedHost("getav.ws", expectedGeneration = newGen))
        assertEquals("getav.ws", store.activeHost)
    }

    // D15: 旧版本升级兼容：保留旧版 activeHost 与自定义域名，并按确认策略初始化为 AUTO
    @Test
    fun migrateLegacy_preservesLegacyHostsAndDefaultsToAuto() {
        val migrated = DomainStore.migrateLegacy(
            legacyActiveHost = "mirror.example.org",
            legacyDomains = listOf("getav.live", "mirror.example.org", "custom2.example.org"),
            storedSelectionMode = null,
            storedOfficial = null,
            storedCustom = null
        )
        assertEquals("mirror.example.org", migrated.activeHost)
        assertEquals(DomainSelectionMode.AUTO, migrated.selectionMode)
        assertTrue(migrated.officialDomains.isEmpty())
        assertEquals(listOf("mirror.example.org", "custom2.example.org"), migrated.customDomains)
    }

    @Test
    fun removeCustomDomain_blocksDeletingCurrentActiveManualCustomHost() {
        val store = DomainStore(
            initial = SiteSnapshotState(
                activeHost = "getav.live",
                selectionMode = DomainSelectionMode.AUTO,
                officialDomains = listOf(OfficialDomain("getav.live", "备用")),
                customDomains = listOf("my.custom.example")
            )
        )
        store.selectManual("my.custom.example")
        assertEquals(DomainRemoveResult.BlockedActiveManual, store.removeCustomDomain("my.custom.example"))
        assertTrue("my.custom.example" in store.customDomains)

        store.selectManual("getav.live")
        assertEquals(DomainRemoveResult.Removed, store.removeCustomDomain("my.custom.example"))
        assertFalse("my.custom.example" in store.customDomains)
    }
}
