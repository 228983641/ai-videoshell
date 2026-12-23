package com.videoshell.app.core.tv

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URI

data class DlnaDevice(
    val name: String,
    val location: String,
    val avTransportControlUrl: String
)

/**
 * 纯原生轻量级 DLNA 投屏引擎（SSDP 局域网发现 + UPnP AVTransport SOAP 投播），
 * 零重型第三方库，可直接把解析出来的 m3u8 / mp4 投屏到客厅电视或电视盒子。
 */
object DlnaCaster {

    private val XML_MEDIA = "text/xml; charset=\"utf-8\"".toMediaType()
    private val LOCATION_RE = Regex("(?im)^LOCATION:\\s*(\\S+)")
    private val FRIENDLY_NAME_RE = Regex("<friendlyName>(.*?)</friendlyName>", RegexOption.IGNORE_CASE)
    private val SERVICE_BLOCK_RE = Regex("<service>([\\s\\S]*?)</service>", RegexOption.IGNORE_CASE)
    private val CONTROL_URL_RE = Regex("<controlURL>(.*?)</controlURL>", RegexOption.IGNORE_CASE)

    suspend fun discoverDevices(
        context: Context,
        client: OkHttpClient,
        timeoutMs: Int = 2500
    ): List<DlnaDevice> =
        withContext(Dispatchers.IO) {
            val locations = LinkedHashSet<String>()
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val multicastLock = runCatching {
                wifiManager?.createMulticastLock("ai_vod_dlna_ssdp")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }.getOrNull()
            try {
                runCatching {
                    val searchMsg = buildString {
                        append("M-SEARCH * HTTP/1.1\r\n")
                        append("HOST: 239.255.255.250:1900\r\n")
                        append("MAN: \"ssdp:discover\"\r\n")
                        append("MX: 2\r\n")
                        append("ST: urn:schemas-upnp-org:service:AVTransport:1\r\n\r\n")
                    }.toByteArray(Charsets.UTF_8)

                    DatagramSocket().use { socket ->
                        socket.soTimeout = 700
                        val group = InetAddress.getByName("239.255.255.250")
                        repeat(2) {
                            socket.send(DatagramPacket(searchMsg, searchMsg.size, group, 1900))
                        }
                        val endAt = System.currentTimeMillis() + timeoutMs
                        val buf = ByteArray(2048)
                        while (System.currentTimeMillis() < endAt) {
                            val packet = DatagramPacket(buf, buf.size)
                            runCatching {
                                socket.receive(packet)
                                val txt = String(packet.data, 0, packet.length, Charsets.UTF_8)
                                LOCATION_RE.find(txt)?.groupValues?.getOrNull(1)?.trim()?.let { locations.add(it) }
                            }
                        }
                    }
                }
            } finally {
                runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
            }

            locations.mapNotNull { loc -> fetchDeviceInfo(client, loc) }
        }

    private fun fetchDeviceInfo(client: OkHttpClient, location: String): DlnaDevice? {
        return runCatching {
            val req = Request.Builder().url(location).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val xml = resp.body?.string().orEmpty()
                val name = FRIENDLY_NAME_RE.find(xml)?.groupValues?.getOrNull(1)?.trim()
                    .orEmpty().ifBlank { URI.create(location).host ?: "DLNA 电视" }

                var ctrlPath: String? = null
                for (m in SERVICE_BLOCK_RE.findAll(xml)) {
                    val block = m.groupValues[1]
                    if (block.contains("AVTransport", ignoreCase = true)) {
                        ctrlPath = CONTROL_URL_RE.find(block)?.groupValues?.getOrNull(1)?.trim()
                        if (!ctrlPath.isNullOrBlank()) break
                    }
                }
                val finalCtrl = ctrlPath?.let { URI.create(location).resolve(it).toString() } ?: return null
                DlnaDevice(name = name, location = location, avTransportControlUrl = finalCtrl)
            }
        }.getOrNull()
    }

    suspend fun castVideo(
        client: OkHttpClient,
        device: DlnaDevice,
        videoUrl: String,
        title: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeUrl = xmlEscape(videoUrl)
            val safeTitle = xmlEscape(title)
            val meta = xmlEscape(
                "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
                    "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
                    "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
                    "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
                    "<dc:title>$safeTitle</dc:title>" +
                    "<upnp:class>object.item.videoItem</upnp:class>" +
                    "<res protocolInfo=\"http-get:*:video/*:*\">$safeUrl</res>" +
                    "</item></DIDL-Lite>"
            )

            val setUriSoap = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body>
                    <u:SetAVTransportURI xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                      <InstanceID>0</InstanceID>
                      <CurrentURI>$safeUrl</CurrentURI>
                      <CurrentURIMetaData>$meta</CurrentURIMetaData>
                    </u:SetAVTransportURI>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()

            sendSoap(client, device.avTransportControlUrl, "SetAVTransportURI", setUriSoap)

            val playSoap = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body>
                    <u:Play xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                      <InstanceID>0</InstanceID>
                      <Speed>1</Speed>
                    </u:Play>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()

            sendSoap(client, device.avTransportControlUrl, "Play", playSoap)
            "已成功投屏到「${device.name}」"
        }
    }

    private fun sendSoap(client: OkHttpClient, url: String, action: String, xmlBody: String) {
        val req = Request.Builder()
            .url(url)
            .header("SOAPACTION", "\"urn:schemas-upnp-org:service:AVTransport:1#$action\"")
            .post(xmlBody.toRequestBody(XML_MEDIA))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("设备拒绝投屏 ($action HTTP ${resp.code})")
            }
        }
    }

    private fun xmlEscape(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
