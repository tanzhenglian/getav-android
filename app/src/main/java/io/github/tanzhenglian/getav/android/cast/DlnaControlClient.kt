package io.github.tanzhenglian.getav.android.cast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.floor
import kotlin.math.max

internal data class DlnaPositionInfo(
    val relTimeSeconds: Double?,
    val trackDurationSeconds: Double?
)

/**
 * UPnP AVTransport:1 与 RenderingControl:1 的 SOAP 报文拼装与响应解析器。
 */
internal object DlnaSoapProtocol {
    const val AV_TRANSPORT_SERVICE = "urn:schemas-upnp-org:service:AVTransport:1"
    const val RENDERING_CONTROL_SERVICE = "urn:schemas-upnp-org:service:RenderingControl:1"

    fun escapeXml(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun formatRelTime(seconds: Double): String {
        val safe = if (seconds.isFinite() && seconds > 0.0) floor(seconds).toLong() else 0L
        val hours = safe / 3600L
        val minutes = (safe % 3600L) / 60L
        val secs = safe % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, secs)
    }

    fun parseRelTimeSeconds(raw: String?): Double? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.equals("NOT_IMPLEMENTED", ignoreCase = true)) return null
        val parts = text.split(':')
        if (parts.size != 3) return null
        val hours = parts[0].toLongOrNull() ?: return null
        val minutes = parts[1].toLongOrNull() ?: return null
        val secPart = parts[2].substringBefore('/').toDoubleOrNull() ?: return null
        if (hours < 0 || minutes < 0 || !secPart.isFinite() || secPart < 0.0) return null
        return hours * 3600.0 + minutes * 60.0 + secPart
    }

    fun buildDidlLiteMetadata(
        title: String,
        mediaUrl: String,
        mimeType: String,
        subtitleUrl: String? = null
    ): String {
        val safeTitle = escapeXml(title.ifBlank { "GetAV Video" })
        val safeMediaUrl = escapeXml(mediaUrl)
        val safeMime = escapeXml(mimeType)
        val subtitleTags = if (!subtitleUrl.isNullOrBlank()) {
            val safeSub = escapeXml(subtitleUrl)
            "<res protocolInfo=\"http-get:*:text/vtt:*\">$safeSub</res>" +
                "<sec:CaptionInfoEx sec:type=\"vtt\">$safeSub</sec:CaptionInfoEx>"
        } else {
            ""
        }
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" " +
            "xmlns:sec=\"http://www.sec.co.kr/\">" +
            "<item id=\"1\" parentID=\"0\" restricted=\"1\">" +
            "<dc:title>$safeTitle</dc:title>" +
            "<upnp:class>object.item.videoItem.movie</upnp:class>" +
            "<res protocolInfo=\"http-get:*:$safeMime:DLNA.ORG_OP=01;DLNA.ORG_FLAGS=01700000000000000000000000000000\">$safeMediaUrl</res>" +
            subtitleTags +
            "</item>" +
            "</DIDL-Lite>"
    }

    fun buildSetAvTransportUriSoap(mediaUrl: String, didlMetadata: String): String =
        buildSoapEnvelope(
            serviceType = AV_TRANSPORT_SERVICE,
            action = "SetAVTransportURI",
            bodyXml = "<InstanceID>0</InstanceID>" +
                "<CurrentURI>${escapeXml(mediaUrl)}</CurrentURI>" +
                "<CurrentURIMetaData>${escapeXml(didlMetadata)}</CurrentURIMetaData>"
        )

    fun buildPlaySoap(): String =
        buildSoapEnvelope(
            serviceType = AV_TRANSPORT_SERVICE,
            action = "Play",
            bodyXml = "<InstanceID>0</InstanceID><Speed>1</Speed>"
        )

    fun buildPauseSoap(): String =
        buildSoapEnvelope(
            serviceType = AV_TRANSPORT_SERVICE,
            action = "Pause",
            bodyXml = "<InstanceID>0</InstanceID>"
        )

    fun buildStopSoap(): String =
        buildSoapEnvelope(
            serviceType = AV_TRANSPORT_SERVICE,
            action = "Stop",
            bodyXml = "<InstanceID>0</InstanceID>"
        )

    fun buildSeekSoap(seconds: Double): String =
        buildSoapEnvelope(
            serviceType = AV_TRANSPORT_SERVICE,
            action = "Seek",
            bodyXml = "<InstanceID>0</InstanceID>" +
                "<Unit>REL_TIME</Unit>" +
                "<Target>${formatRelTime(seconds)}</Target>"
        )

    fun buildGetPositionInfoSoap(): String =
        buildSoapEnvelope(
            serviceType = AV_TRANSPORT_SERVICE,
            action = "GetPositionInfo",
            bodyXml = "<InstanceID>0</InstanceID>"
        )

    fun buildGetTransportInfoSoap(): String =
        buildSoapEnvelope(
            serviceType = AV_TRANSPORT_SERVICE,
            action = "GetTransportInfo",
            bodyXml = "<InstanceID>0</InstanceID>"
        )

    fun buildGetVolumeSoap(): String =
        buildSoapEnvelope(
            serviceType = RENDERING_CONTROL_SERVICE,
            action = "GetVolume",
            bodyXml = "<InstanceID>0</InstanceID><Channel>Master</Channel>"
        )

    fun buildSetVolumeSoap(volume: Int): String {
        val clamped = max(0, minOf(100, volume))
        return buildSoapEnvelope(
            serviceType = RENDERING_CONTROL_SERVICE,
            action = "SetVolume",
            bodyXml = "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>$clamped</DesiredVolume>"
        )
    }

    fun parsePositionInfo(xml: String): DlnaPositionInfo {
        val rel = findFirstTagText(xml, "RelTime")
        val duration = findFirstTagText(xml, "TrackDuration")
        return DlnaPositionInfo(
            relTimeSeconds = parseRelTimeSeconds(rel),
            trackDurationSeconds = parseRelTimeSeconds(duration)
        )
    }

    fun parseTransportState(xml: String): String? =
        findFirstTagText(xml, "CurrentTransportState")?.trim()?.uppercase(Locale.ROOT)

    fun parseVolume(xml: String): Int? =
        findFirstTagText(xml, "CurrentVolume")?.trim()?.toIntOrNull()?.coerceIn(0, 100)

    private fun buildSoapEnvelope(
        serviceType: String,
        action: String,
        bodyXml: String
    ): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body>" +
            "<u:$action xmlns:u=\"$serviceType\">$bodyXml</u:$action>" +
            "</s:Body>" +
            "</s:Envelope>"

    private fun findFirstTagText(xml: String, targetLocalName: String): String? {
        val cleaned = xml.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (cleaned.isEmpty()) return null
        val doc = runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            factory.newDocumentBuilder()
                .parse(ByteArrayInputStream(cleaned.toByteArray(Charsets.UTF_8)))
        }.getOrNull() ?: return null

        val root = doc.documentElement ?: return null
        return findElementText(root, targetLocalName)
    }

    private fun findElementText(element: Element, targetLocalName: String): String? {
        val name = element.localName?.takeIf { it.isNotBlank() } ?: element.tagName.substringAfter(':')
        if (name.equals(targetLocalName, ignoreCase = true)) {
            return element.textContent?.trim()
        }
        val children = element.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE) {
                val found = findElementText(child as Element, targetLocalName)
                if (found != null) return found
            }
        }
        return null
    }
}

/**
 * 面向局域网电视的 UPnP SOAP 控制客户端。
 */
internal class DlnaControlClient(
    private val httpClient: OkHttpClient = defaultControlClient()
) {
    suspend fun setAvTransportUri(
        device: DlnaDevice,
        mediaUrl: String,
        title: String,
        mimeType: String,
        subtitleUrl: String? = null
    ) {
        val metadata = DlnaSoapProtocol.buildDidlLiteMetadata(
            title = title,
            mediaUrl = mediaUrl,
            mimeType = mimeType,
            subtitleUrl = subtitleUrl
        )
        val withMetaResult = runCatching {
            postSoap(
                controlUrl = device.avTransportControlUrl,
                serviceType = DlnaSoapProtocol.AV_TRANSPORT_SERVICE,
                action = "SetAVTransportURI",
                soapXml = DlnaSoapProtocol.buildSetAvTransportUriSoap(mediaUrl, metadata)
            )
        }
        if (withMetaResult.isSuccess) return

        // 部分精简 DLNA 渲染器对扩展 DIDL 元数据较严格，失败时回退空元数据重试一次
        postSoap(
            controlUrl = device.avTransportControlUrl,
            serviceType = DlnaSoapProtocol.AV_TRANSPORT_SERVICE,
            action = "SetAVTransportURI",
            soapXml = DlnaSoapProtocol.buildSetAvTransportUriSoap(mediaUrl, "")
        )
    }

    suspend fun play(device: DlnaDevice) {
        postSoap(
            controlUrl = device.avTransportControlUrl,
            serviceType = DlnaSoapProtocol.AV_TRANSPORT_SERVICE,
            action = "Play",
            soapXml = DlnaSoapProtocol.buildPlaySoap()
        )
    }

    suspend fun pause(device: DlnaDevice) {
        postSoap(
            controlUrl = device.avTransportControlUrl,
            serviceType = DlnaSoapProtocol.AV_TRANSPORT_SERVICE,
            action = "Pause",
            soapXml = DlnaSoapProtocol.buildPauseSoap()
        )
    }

    suspend fun stop(device: DlnaDevice) {
        postSoap(
            controlUrl = device.avTransportControlUrl,
            serviceType = DlnaSoapProtocol.AV_TRANSPORT_SERVICE,
            action = "Stop",
            soapXml = DlnaSoapProtocol.buildStopSoap()
        )
    }

    suspend fun seek(device: DlnaDevice, seconds: Double) {
        postSoap(
            controlUrl = device.avTransportControlUrl,
            serviceType = DlnaSoapProtocol.AV_TRANSPORT_SERVICE,
            action = "Seek",
            soapXml = DlnaSoapProtocol.buildSeekSoap(seconds)
        )
    }

    suspend fun getPositionInfo(device: DlnaDevice): DlnaPositionInfo {
        val xml = postSoap(
            controlUrl = device.avTransportControlUrl,
            serviceType = DlnaSoapProtocol.AV_TRANSPORT_SERVICE,
            action = "GetPositionInfo",
            soapXml = DlnaSoapProtocol.buildGetPositionInfoSoap()
        )
        return DlnaSoapProtocol.parsePositionInfo(xml)
    }

    suspend fun getTransportState(device: DlnaDevice): String? {
        val xml = postSoap(
            controlUrl = device.avTransportControlUrl,
            serviceType = DlnaSoapProtocol.AV_TRANSPORT_SERVICE,
            action = "GetTransportInfo",
            soapXml = DlnaSoapProtocol.buildGetTransportInfoSoap()
        )
        return DlnaSoapProtocol.parseTransportState(xml)
    }

    suspend fun getVolume(device: DlnaDevice): Int? {
        val controlUrl = device.renderingControlUrl ?: return null
        val xml = postSoap(
            controlUrl = controlUrl,
            serviceType = DlnaSoapProtocol.RENDERING_CONTROL_SERVICE,
            action = "GetVolume",
            soapXml = DlnaSoapProtocol.buildGetVolumeSoap()
        )
        return DlnaSoapProtocol.parseVolume(xml)
    }

    suspend fun setVolume(device: DlnaDevice, volume: Int) {
        val controlUrl = device.renderingControlUrl ?: return
        postSoap(
            controlUrl = controlUrl,
            serviceType = DlnaSoapProtocol.RENDERING_CONTROL_SERVICE,
            action = "SetVolume",
            soapXml = DlnaSoapProtocol.buildSetVolumeSoap(volume)
        )
    }

    private suspend fun postSoap(
        controlUrl: String,
        serviceType: String,
        action: String,
        soapXml: String
    ): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(controlUrl)
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .header("SOAPACTION", "\"$serviceType#$action\"")
            .header("Connection", "close")
            .post(soapXml.toRequestBody(XML_MEDIA_TYPE))
            .build()
        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("DLNA $action 失败 (HTTP ${response.code})")
            }
            body
        }
    }

    companion object {
        private val XML_MEDIA_TYPE = "text/xml; charset=utf-8".toMediaType()

        private fun defaultControlClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
