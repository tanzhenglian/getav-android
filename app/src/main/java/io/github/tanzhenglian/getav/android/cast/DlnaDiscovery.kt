package io.github.tanzhenglian.getav.android.cast

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/**
 * SSDP 响应与 UPnP 设备描述 XML 纯逻辑解析器，便于 JVM 单元测试直接验证。
 */
internal object DlnaDiscoveryParser {
    private const val AV_TRANSPORT_PREFIX = "urn:schemas-upnp-org:service:AVTransport:"
    private const val RENDERING_CONTROL_PREFIX = "urn:schemas-upnp-org:service:RenderingControl:"

    fun parseSsdpLocation(packetText: String): String? {
        for (rawLine in packetText.lineSequence()) {
            val line = rawLine.trim()
            if (line.regionMatches(0, "location:", 0, 9, ignoreCase = true)) {
                val url = line.substring(9).trim()
                if (url.startsWith("http://", ignoreCase = true) ||
                    url.startsWith("https://", ignoreCase = true)
                ) {
                    return url
                }
            }
        }
        return null
    }

    fun parseDeviceDescriptionXml(xml: String, locationUrl: String): DlnaDevice? {
        val cleaned = xml.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (cleaned.isEmpty()) return null

        val document = runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            factory.newDocumentBuilder()
                .parse(ByteArrayInputStream(cleaned.toByteArray(Charsets.UTF_8)))
        }.getOrNull() ?: return null

        val root = document.documentElement ?: return null
        val urlBase = directChildText(root, "URLBase")?.takeIf { it.isNotBlank() } ?: locationUrl
        val host = runCatching { URI(locationUrl).host.orEmpty() }.getOrDefault("")

        val devices = collectDeviceElements(root)
        for (deviceEl in devices) {
            var avTransportUrl: String? = null
            var renderingControlUrl: String? = null
            val serviceList = directChildElements(deviceEl, "serviceList").firstOrNull()
            val services = serviceList?.let { directChildElements(it, "service") }.orEmpty()
            for (serviceEl in services) {
                val serviceType = directChildText(serviceEl, "serviceType").orEmpty().trim()
                val rawControl = directChildText(serviceEl, "controlURL").orEmpty().trim()
                if (rawControl.isEmpty()) continue
                val resolvedControl = resolveControlUrl(urlBase, rawControl) ?: continue
                when {
                    serviceType.startsWith(AV_TRANSPORT_PREFIX, ignoreCase = true) -> {
                        if (avTransportUrl == null) avTransportUrl = resolvedControl
                    }
                    serviceType.startsWith(RENDERING_CONTROL_PREFIX, ignoreCase = true) -> {
                        if (renderingControlUrl == null) renderingControlUrl = resolvedControl
                    }
                }
            }
            if (avTransportUrl != null) {
                val friendlyName = directChildText(deviceEl, "friendlyName")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: directChildText(deviceEl, "modelName")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: host.ifBlank { "智能电视" }
                val udn = directChildText(deviceEl, "UDN").orEmpty().trim()
                val manufacturer = directChildText(deviceEl, "manufacturer").orEmpty().trim()
                val modelName = directChildText(deviceEl, "modelName").orEmpty().trim()
                return DlnaDevice(
                    udn = udn,
                    friendlyName = friendlyName,
                    manufacturer = manufacturer,
                    modelName = modelName,
                    host = host,
                    locationUrl = locationUrl,
                    avTransportControlUrl = avTransportUrl,
                    renderingControlUrl = renderingControlUrl
                )
            }
        }
        return null
    }

    internal fun resolveControlUrl(baseUrl: String, controlUrl: String): String? {
        val trimmed = controlUrl.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        return runCatching {
            val base = URI(baseUrl)
            if (trimmed.startsWith("/")) {
                val portPart = if (base.port > 0) ":${base.port}" else ""
                "${base.scheme}://${base.host}$portPart$trimmed"
            } else {
                base.resolve(trimmed).toASCIIString()
            }
        }.getOrNull()
    }

    private fun collectDeviceElements(root: Element): List<Element> {
        val out = ArrayList<Element>()
        fun visit(element: Element) {
            if (localTagName(element).equals("device", ignoreCase = true)) {
                out.add(element)
            }
            val children = element.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                if (child.nodeType == Node.ELEMENT_NODE) {
                    visit(child as Element)
                }
            }
        }
        visit(root)
        return out
    }

    private fun directChildElements(parent: Element, name: String): List<Element> {
        val out = ArrayList<Element>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE) {
                val el = child as Element
                if (localTagName(el).equals(name, ignoreCase = true)) {
                    out.add(el)
                }
            }
        }
        return out
    }

    private fun directChildText(parent: Element, name: String): String? {
        val el = directChildElements(parent, name).firstOrNull() ?: return null
        return el.textContent?.trim()
    }

    private fun localTagName(element: Element): String {
        val local = element.localName
        if (!local.isNullOrBlank()) return local
        return element.tagName.substringAfter(':')
    }
}

/**
 * 局域网 SSDP / UPnP 电视设备发现器。
 */
internal class DlnaDiscovery(
    private val httpClient: OkHttpClient = defaultDiscoveryClient()
) {
    suspend fun discover(
        context: Context,
        timeoutMs: Long = DEFAULT_SCAN_TIMEOUT_MS,
        onDeviceFound: (DlnaDevice) -> Unit = {}
    ): List<DlnaDevice> = withContext(Dispatchers.IO) {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("getav-dlna-ssdp")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        val foundByKey = ConcurrentHashMap<String, DlnaDevice>()
        val seenLocations = ConcurrentHashMap.newKeySet<String>()

        try {
            coroutineScope {
                val fetchJobs = Collections.synchronizedList(mutableListOf<Deferred<Unit>>())
                DatagramSocket().use { socket ->
                    socket.reuseAddress = true
                    socket.soTimeout = SOCKET_POLL_TIMEOUT_MS
                    val group = InetAddress.getByName(SSDP_MULTICAST_HOST)

                    sendSearchBurst(socket, group, includeAll = false)

                    val startMs = System.currentTimeMillis()
                    var secondBurstSent = false
                    val buffer = ByteArray(4096)

                    while (System.currentTimeMillis() - startMs < timeoutMs) {
                        val elapsed = System.currentTimeMillis() - startMs
                        if (!secondBurstSent && elapsed >= SECOND_BURST_DELAY_MS) {
                            secondBurstSent = true
                            sendSearchBurst(socket, group, includeAll = true)
                        }
                        val packet = DatagramPacket(buffer, buffer.size)
                        try {
                            socket.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            continue
                        }
                        val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        val location = DlnaDiscoveryParser.parseSsdpLocation(text) ?: continue
                        if (!seenLocations.add(location)) continue

                        fetchJobs.add(
                            async(Dispatchers.IO) {
                                val device = fetchDeviceDescription(location) ?: return@async
                                val existing = foundByKey.putIfAbsent(device.stableId, device)
                                if (existing == null) {
                                    onDeviceFound(device)
                                }
                            }
                        )
                    }
                }
                fetchJobs.awaitAll()
            }
        } catch (e: Exception) {
            Log.w("GetAV", "DlnaDiscovery scan failed: ${e.message}")
        } finally {
            runCatching {
                if (multicastLock?.isHeld == true) {
                    multicastLock.release()
                }
            }
        }

        foundByKey.values.sortedBy { it.friendlyName.lowercase(Locale.ROOT) }
    }

    private fun sendSearchBurst(
        socket: DatagramSocket,
        group: InetAddress,
        includeAll: Boolean
    ) {
        val targets = if (includeAll) {
            listOf(
                "urn:schemas-upnp-org:device:MediaRenderer:1",
                "urn:schemas-upnp-org:service:AVTransport:1",
                "ssdp:all"
            )
        } else {
            listOf(
                "urn:schemas-upnp-org:device:MediaRenderer:1",
                "urn:schemas-upnp-org:service:AVTransport:1"
            )
        }
        for (st in targets) {
            val payload = buildMSearchRequest(st).toByteArray(Charsets.UTF_8)
            val packet = DatagramPacket(payload, payload.size, group, SSDP_PORT)
            runCatching { socket.send(packet) }
        }
    }

    private fun fetchDeviceDescription(locationUrl: String): DlnaDevice? {
        val request = Request.Builder()
            .url(locationUrl)
            .header("User-Agent", "GetAV/1.0 UPnP/1.1")
            .get()
            .build()
        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val xml = response.body?.string().orEmpty()
                DlnaDiscoveryParser.parseDeviceDescriptionXml(xml, locationUrl)
            }
        }.getOrNull()
    }

    companion object {
        private const val SSDP_MULTICAST_HOST = "239.255.255.250"
        private const val SSDP_PORT = 1900
        private const val DEFAULT_SCAN_TIMEOUT_MS = 3200L
        private const val SECOND_BURST_DELAY_MS = 650L
        private const val SOCKET_POLL_TIMEOUT_MS = 350

        internal fun buildMSearchRequest(searchTarget: String): String =
            "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: $SSDP_MULTICAST_HOST:$SSDP_PORT\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 2\r\n" +
                "ST: $searchTarget\r\n" +
                "USER-AGENT: Android/14 UPnP/1.1 GetAV/1.0\r\n" +
                "\r\n"

        /**
         * 查找手机当前的 Wi-Fi / 局域网 IPv4 地址（优先 wlan/eth/en，规避蜂窝与 VPN 虚拟网卡）。
         */
        fun findLocalLanIpv4Address(): String? {
            val candidates = ArrayList<Pair<Int, String>>()
            val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull()
                ?: return null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val up = runCatching { iface.isUp && !iface.isLoopback && !iface.isVirtual }.getOrDefault(false)
                if (!up) continue
                val name = iface.name.orEmpty().lowercase(Locale.ROOT)
                if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet") ||
                    name.startsWith("ccmni") || name.startsWith("dummy")
                ) {
                    continue
                }
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        val priority = when {
                            name.startsWith("wlan") || name.startsWith("wifi") -> 0
                            name.startsWith("eth") || name.startsWith("en") -> 1
                            name.startsWith("ap") || name.startsWith("swlan") -> 2
                            addr.isSiteLocalAddress -> 3
                            else -> 4
                        }
                        candidates.add(priority to ip)
                    }
                }
            }
            return candidates.minByOrNull { it.first }?.second
        }

        private fun defaultDiscoveryClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
