package io.github.tanzhenglian.getav.android.cast

import io.github.tanzhenglian.getav.android.web.FilmSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class TvCastTest {

    @Test
    fun parseSsdpLocationHandlesCaseAndRejectsInvalidSchemes() {
        val packet = "HTTP/1.1 200 OK\r\n" +
            "CACHE-CONTROL: max-age=1800\r\n" +
            "location:   http://192.168.1.88:49152/description.xml  \r\n" +
            "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
        assertEquals("http://192.168.1.88:49152/description.xml", DlnaDiscoveryParser.parseSsdpLocation(packet))

        val badPacket = "HTTP/1.1 200 OK\r\nLOCATION: file:///etc/passwd\r\n\r\n"
        assertNull(DlnaDiscoveryParser.parseSsdpLocation(badPacket))
    }

    @Test
    fun parseDeviceDescriptionXmlExtractsXiaomiMediaRendererAndControlUrls() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <specVersion><major>1</major><minor>0</minor></specVersion>
              <device>
                <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                <friendlyName>客厅的小米电视</friendlyName>
                <manufacturer>Xiaomi</manufacturer>
                <modelName>MiTV-AXSO0</modelName>
                <UDN>uuid:xiaomi-tv-1234</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>
                    <controlURL>/_urn:schemas-upnp-org:service:AVTransport_control</controlURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId>
                    <controlURL>RenderingControl/control</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()

        val device = DlnaDiscoveryParser.parseDeviceDescriptionXml(
            xml = xml,
            locationUrl = "http://192.168.31.66:49152/upnp/desc.xml"
        )
        assertNotNull(device)
        assertEquals("uuid:xiaomi-tv-1234", device!!.udn)
        assertEquals("客厅的小米电视", device.friendlyName)
        assertEquals("Xiaomi", device.manufacturer)
        assertEquals("MiTV-AXSO0", device.modelName)
        assertEquals("192.168.31.66", device.host)
        assertEquals(
            "http://192.168.31.66:49152/_urn:schemas-upnp-org:service:AVTransport_control",
            device.avTransportControlUrl
        )
        assertEquals(
            "http://192.168.31.66:49152/upnp/RenderingControl/control",
            device.renderingControlUrl
        )
    }

    @Test
    fun parseDeviceDescriptionXmlIgnoresNonRendererDevices() {
        val routerXml = """
            <?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType>
                <friendlyName>MiRouter</friendlyName>
                <UDN>uuid:router-1</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType>
                    <controlURL>/ctl/IPConn</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()

        assertNull(
            DlnaDiscoveryParser.parseDeviceDescriptionXml(
                xml = routerXml,
                locationUrl = "http://192.168.31.1:5000/rootDesc.xml"
            )
        )
    }

    @Test
    fun soapProtocolFormatsTimesEscapesDidlAndParsesResponses() {
        assertEquals("00:00:00", DlnaSoapProtocol.formatRelTime(-5.0))
        assertEquals("01:05:09", DlnaSoapProtocol.formatRelTime(3909.8))
        assertEquals(3909.5, DlnaSoapProtocol.parseRelTimeSeconds("01:05:09.500")!!, 0.001)
        assertNull(DlnaSoapProtocol.parseRelTimeSeconds("NOT_IMPLEMENTED"))

        val didl = DlnaSoapProtocol.buildDidlLiteMetadata(
            title = "A & B <Demo> \"1\"",
            mediaUrl = "http://192.168.1.10:8080/cast/abc/index.m3u8?a=1&b=2",
            mimeType = "application/vnd.apple.mpegurl",
            subtitleUrl = "http://192.168.1.10:8080/cast/abc/subtitle.vtt"
        )
        assertTrue(didl.contains("A &amp; B &lt;Demo&gt; &quot;1&quot;"))
        assertTrue(didl.contains("sec:CaptionInfoEx"))

        val soap = DlnaSoapProtocol.buildSetAvTransportUriSoap(
            mediaUrl = "http://192.168.1.10:8080/cast/abc/index.m3u8",
            didlMetadata = didl
        )
        assertTrue(soap.contains("&lt;DIDL-Lite"))
        assertTrue(soap.contains("<u:SetAVTransportURI"))

        val posXml = """
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
              <s:Body>
                <u:GetPositionInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <Track>1</Track>
                  <TrackDuration>01:12:30</TrackDuration>
                  <RelTime>00:10:15</RelTime>
                </u:GetPositionInfoResponse>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        val pos = DlnaSoapProtocol.parsePositionInfo(posXml)
        assertEquals(615.0, pos.relTimeSeconds!!, 0.001)
        assertEquals(4350.0, pos.trackDurationSeconds!!, 0.001)

        val transportXml = """
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
              <s:Body>
                <u:GetTransportInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <CurrentTransportState>PLAYING</CurrentTransportState>
                </u:GetTransportInfoResponse>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        assertEquals("PLAYING", DlnaSoapProtocol.parseTransportState(transportXml))

        val volXml = """
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
              <s:Body>
                <u:GetVolumeResponse xmlns:u="urn:schemas-upnp-org:service:RenderingControl:1">
                  <CurrentVolume>42</CurrentVolume>
                </u:GetVolumeResponse>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        assertEquals(42, DlnaSoapProtocol.parseVolume(volXml))
    }

    @Test
    fun relayServerServesOfflineDirectoryWithRewriteRangeAndPathProtection() {
        val tempDir = Files.createTempDirectory("getav-cast-offline").toFile()
        val secretFile = File(tempDir.parentFile, "secret-outside.txt").apply {
            writeText("TOP_SECRET")
        }
        val relay = CastMediaRelayServer(
            upstreamFetcher = object : CastUpstreamFetcher {
                override fun fetch(
                    url: String,
                    source: FilmSource,
                    method: String,
                    rangeHeader: String?
                ): UpstreamStreamResponse = error("offline mode should not call upstream")
            }
        )
        try {
            File(tempDir, "key-0.bin").writeBytes(byteArrayOf(1, 2, 3, 4))
            File(tempDir, "init-0.mp4").writeBytes("INITDATA".toByteArray())
            File(tempDir, "seg-0.ts").writeBytes("0123456789ABCDEF".toByteArray())
            File(tempDir, "subtitle.vtt").writeText("WEBVTT\n\n00:00:01.000 --> 00:00:03.000\n你好\n")
            File(tempDir, "index.m3u8").writeText(
                """
                #EXTM3U
                #EXT-X-VERSION:3
                #EXT-X-KEY:METHOD=AES-128,URI="key-0.bin"
                #EXT-X-MAP:URI="init-0.mp4"
                #EXTINF:4.0,
                seg-0.ts
                #EXT-X-ENDLIST
                """.trimIndent()
            )

            val endpoints = relay.start(
                lanHost = "127.0.0.1",
                source = CastMediaSource.OfflineDirectory(
                    filmId = "film-1",
                    title = "Offline Movie",
                    movieDir = tempDir,
                    hasSubtitle = true,
                    qualityLabel = "1080p"
                )
            )
            assertNotNull(endpoints.subtitleUrl)

            // 1. index.m3u8 重写为绝对 URL
            val playlistResp = httpRequest(endpoints.mediaUrl, "GET")
            assertEquals(200, playlistResp.code)
            val playlistText = String(playlistResp.body, Charsets.UTF_8)
            val basePrefix = endpoints.mediaUrl.substringBeforeLast('/')
            assertTrue(playlistText.contains("URI=\"$basePrefix/file/key-0.bin\""))
            assertTrue(playlistText.contains("URI=\"$basePrefix/file/init-0.mp4\""))
            assertTrue(playlistText.contains("$basePrefix/file/seg-0.ts"))

            // 2. HEAD 请求只返回头与长度
            val headResp = httpRequest("$basePrefix/file/seg-0.ts", "HEAD")
            assertEquals(200, headResp.code)
            assertEquals("16", headResp.headers["content-length"])
            assertEquals(0, headResp.body.size)

            // 3. Range 断点分段请求返回 206
            val rangeResp = httpRequest("$basePrefix/file/seg-0.ts", "GET", range = "bytes=4-9")
            assertEquals(206, rangeResp.code)
            assertEquals("bytes 4-9/16", rangeResp.headers["content-range"])
            assertEquals("456789", String(rangeResp.body, Charsets.UTF_8))

            // 4. 字幕文件可读
            val subResp = httpRequest(endpoints.subtitleUrl!!, "GET")
            assertEquals(200, subResp.code)
            assertTrue(String(subResp.body, Charsets.UTF_8).contains("你好"))

            // 5. 错误 token 拒绝
            val badTokenResp = httpRequest("http://127.0.0.1:${relay.port}/cast/wrongtoken/index.m3u8", "GET")
            assertEquals(404, badTokenResp.code)

            // 6. 目录穿越拒绝
            val traversalResp = httpRequest("$basePrefix/file/..%2Fsecret-outside.txt", "GET")
            assertEquals(403, traversalResp.code)
        } finally {
            relay.stop()
            secretFile.delete()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun relayServerRewritesOnlineHlsAndBlocksUnregisteredProxyIds() {
        val fetchedLog = CopyOnWriteArrayList<String>()
        val fakeFetcher = object : CastUpstreamFetcher {
            override fun fetch(
                url: String,
                source: FilmSource,
                method: String,
                rangeHeader: String?
            ): UpstreamStreamResponse {
                fetchedLog.add("$method|$url|${rangeHeader.orEmpty()}")
                return when (url) {
                    "https://cdn.example.com/v1/1080p/index.txt" -> {
                        val body = """
                            #EXTM3U
                            #EXT-X-VERSION:3
                            #EXT-X-KEY:METHOD=AES-128,URI="enc.key"
                            #EXTINF:5.0,
                            chunk_001.ts
                            #EXT-X-ENDLIST
                        """.trimIndent().toByteArray(Charsets.UTF_8)
                        UpstreamStreamResponse(
                            statusCode = 200,
                            contentType = "text/plain",
                            contentLength = body.size.toLong(),
                            contentRange = null,
                            acceptRanges = "bytes",
                            finalUrl = url,
                            bodyStream = ByteArrayInputStream(body)
                        )
                    }
                    "https://cdn.example.com/v1/1080p/enc.key" -> {
                        val key = byteArrayOf(9, 8, 7, 6)
                        UpstreamStreamResponse(200, "application/octet-stream", key.size.toLong(), null, "bytes", url, ByteArrayInputStream(key))
                    }
                    "https://cdn.example.com/v1/1080p/chunk_001.ts" -> {
                        val seg = "TS_PAYLOAD_OK".toByteArray(Charsets.UTF_8)
                        UpstreamStreamResponse(200, "video/mp2t", seg.size.toLong(), null, "bytes", url, ByteArrayInputStream(seg))
                    }
                    else -> UpstreamStreamResponse(404, "text/plain", 0, null, null, url, null)
                }
            }
        }

        val relay = CastMediaRelayServer(upstreamFetcher = fakeFetcher)
        try {
            val master = """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1920x1080
                1080p/index.txt
            """.trimIndent()
            val filmSource = FilmSource(
                url = "https://cdn.example.com/v1/master.m3u8",
                page = "https://site.example.com/film/123",
                userAgent = "TestUA/1.0",
                isHls = true,
                masterPlaylist = master
            )
            val preloadedSub = "WEBVTT\n\n00:00:00.000 --> 00:00:02.000\n在线字幕\n".toByteArray(Charsets.UTF_8)
            val endpoints = relay.start(
                lanHost = "127.0.0.1",
                source = CastMediaSource.OnlineStream(
                    filmId = "film-2",
                    title = "Online HLS",
                    filmSource = filmSource,
                    preferredPlaylistUrl = null,
                    qualityLabel = "1080p",
                    preloadedSubtitleBytes = preloadedSub,
                    subtitleUrl = "https://sub.example.com/zh.vtt"
                )
            )
            val basePrefix = endpoints.mediaUrl.substringBeforeLast('/')

            // 1. 主播放列表重写子清晰度为 /playlist/<id>.m3u8
            val masterResp = httpRequest(endpoints.mediaUrl, "GET")
            assertEquals(200, masterResp.code)
            val masterText = String(masterResp.body, Charsets.UTF_8)
            val variantUrl = masterText.lineSequence().first { it.startsWith("$basePrefix/playlist/") }

            // 2. 子清晰度播放列表拉取上游 /index.txt 并重写 key 与 ts 为 /asset/<id>
            val variantResp = httpRequest(variantUrl, "GET")
            assertEquals(200, variantResp.code)
            val variantText = String(variantResp.body, Charsets.UTF_8)
            val keyUrl = Regex("""URI="([^"]+)"""").find(variantText)!!.groupValues[1]
            val segUrl = variantText.lineSequence().first { it.startsWith("$basePrefix/asset/") }

            val keyResp = httpRequest(keyUrl, "GET")
            assertEquals(200, keyResp.code)
            assertArrayEquals(byteArrayOf(9, 8, 7, 6), keyResp.body)

            val segResp = httpRequest(segUrl, "GET")
            assertEquals(200, segResp.code)
            assertEquals("TS_PAYLOAD_OK", String(segResp.body, Charsets.UTF_8))

            // 3. 预加载字幕直接命中内存，无需请求上游字幕地址
            val subResp = httpRequest(endpoints.subtitleUrl!!, "GET")
            assertEquals(200, subResp.code)
            assertTrue(String(subResp.body, Charsets.UTF_8).contains("在线字幕"))
            assertTrue(fetchedLog.none { it.contains("sub.example.com") })

            // 4. 未在白名单注册的任意 ID 返回 404，防止开放代理
            val forgedResp = httpRequest("$basePrefix/asset/99999.ts", "GET")
            assertEquals(404, forgedResp.code)
        } finally {
            relay.stop()
        }
    }

    private data class SimpleHttpResult(
        val code: Int,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    private fun httpRequest(url: String, method: String, range: String? = null): SimpleHttpResult {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 3000
            readTimeout = 3000
            if (range != null) {
                setRequestProperty("Range", range)
            }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val body = if (method == "HEAD" || stream == null) ByteArray(0) else stream.readBytes()
            val headers = buildMap {
                conn.headerFields.forEach { (k, v) ->
                    if (k != null && !v.isNullOrEmpty()) {
                        put(k.lowercase(), v.first())
                    }
                }
            }
            SimpleHttpResult(code, headers, body)
        } finally {
            conn.disconnect()
        }
    }
}
