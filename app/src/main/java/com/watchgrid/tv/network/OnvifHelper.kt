package com.watchgrid.tv.network

import android.util.Base64
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class DiscoveredCamera(
    val ip: String,
    val port: Int,
    val name: String,
    val xAddr: String
)

object OnvifHelper {

    fun discoverCameras(timeoutMs: Int = 3500): List<DiscoveredCamera> {
        val results = linkedMapOf<String, DiscoveredCamera>()
        val probeId = "uuid:${UUID.randomUUID()}"
        val probeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
                xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
              <e:Header>
                <w:MessageID>$probeId</w:MessageID>
                <w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
                <w:Action a:mustUnderstand="true" xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
              </e:Header>
              <e:Body>
                <d:Probe>
                  <d:Types>dn:NetworkVideoTransmitter</d:Types>
                </d:Probe>
              </e:Body>
            </e:Envelope>
        """.trimIndent()

        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket()
            socket.broadcast = true
            socket.soTimeout = 700
            val bytes = probeXml.toByteArray(Charsets.UTF_8)
            val multicastAddr = InetAddress.getByName("239.255.255.250")
            val packet = DatagramPacket(bytes, bytes.size, multicastAddr, 3702)
            socket.send(packet)
            // Send second probe for reliability over Wi-Fi
            socket.send(packet)

            val buf = ByteArray(8192)
            val endTime = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < endTime) {
                try {
                    val recv = DatagramPacket(buf, buf.size)
                    socket.receive(recv)
                    val response = String(recv.data, 0, recv.length, Charsets.UTF_8)
                    val parsed = parseProbeMatch(response, recv.address.hostAddress ?: "")
                    if (parsed != null && !results.containsKey(parsed.ip)) {
                        results[parsed.ip] = parsed
                    }
                } catch (_: SocketTimeoutException) {
                    // continue until overall timeout
                }
            }
        } catch (_: Exception) {
            // Network unavailable or multicast blocked
        } finally {
            try { socket?.close() } catch (_: Exception) {}
        }
        return results.values.toList()
    }

    private fun parseProbeMatch(xml: String, fallbackIp: String): DiscoveredCamera? {
        val xAddrMatch = Regex("<[^>]*XAddrs[^>]*>([^<]+)</[^>]*XAddrs>", RegexOption.IGNORE_CASE)
            .find(xml)?.groupValues?.getOrNull(1)?.trim() ?: return null
        val firstUrl = xAddrMatch.split(Regex("\\s+")).firstOrNull() ?: return null
        return try {
            val uri = URI(firstUrl)
            val ip = uri.host ?: fallbackIp
            if (ip.isBlank()) return null
            val port = if (uri.port > 0) uri.port else 80
            val scopesMatch = Regex("<[^>]*Scopes[^>]*>([^<]+)</[^>]*Scopes>", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1) ?: ""
            val nameMatch = Regex("onvif://www\\.onvif\\.org/name/([^\\s]+)", RegexOption.IGNORE_CASE)
                .find(scopesMatch)?.groupValues?.getOrNull(1)
            val friendlyName = nameMatch?.replace("%20", " ")?.replace("_", " ") ?: "ONVIF Camera ($ip)"
            DiscoveredCamera(ip = ip, port = port, name = friendlyName, xAddr = firstUrl)
        } catch (_: Exception) {
            null
        }
    }

    fun ptzContinuousMove(
        host: String,
        onvifPort: Int,
        username: String,
        password: String,
        pan: Float,
        tilt: Float,
        zoom: Float,
        profileToken: String = "Profile_1"
    ): Boolean {
        val body = """
            <ContinuousMove xmlns="http://www.onvif.org/ver20/ptz/wsdl">
              <ProfileToken>$profileToken</ProfileToken>
              <Velocity>
                <PanTilt x="$pan" y="$tilt" xmlns="http://www.onvif.org/ver10/schema"/>
                <Zoom x="$zoom" xmlns="http://www.onvif.org/ver10/schema"/>
              </Velocity>
            </ContinuousMove>
        """.trimIndent()
        return sendSoap(host, onvifPort, "/onvif/ptz_service", username, password, body)
    }

    fun ptzStop(
        host: String,
        onvifPort: Int,
        username: String,
        password: String,
        profileToken: String = "Profile_1"
    ): Boolean {
        val body = """
            <Stop xmlns="http://www.onvif.org/ver20/ptz/wsdl">
              <ProfileToken>$profileToken</ProfileToken>
              <PanTilt>true</PanTilt>
              <Zoom>true</Zoom>
            </Stop>
        """.trimIndent()
        return sendSoap(host, onvifPort, "/onvif/ptz_service", username, password, body)
    }

    fun ptzGotoPreset(
        host: String,
        onvifPort: Int,
        username: String,
        password: String,
        presetIndex: Int,
        profileToken: String = "Profile_1"
    ): Boolean {
        val body = """
            <GotoPreset xmlns="http://www.onvif.org/ver20/ptz/wsdl">
              <ProfileToken>$profileToken</ProfileToken>
              <PresetToken>$presetIndex</PresetToken>
            </GotoPreset>
        """.trimIndent()
        return sendSoap(host, onvifPort, "/onvif/ptz_service", username, password, body)
    }

    private fun buildSecurityHeader(username: String, password: String): String {
        if (username.isBlank()) return ""
        val nonceBytes = ByteArray(16)
        SecureRandom().nextBytes(nonceBytes)
        val nonceB64 = Base64.encodeToString(nonceBytes, Base64.NO_WRAP)
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        val created = sdf.format(Date())

        val md = MessageDigest.getInstance("SHA-1")
        md.update(nonceBytes)
        md.update(created.toByteArray(Charsets.UTF_8))
        md.update(password.toByteArray(Charsets.UTF_8))
        val digestB64 = Base64.encodeToString(md.digest(), Base64.NO_WRAP)

        return """
            <Security s:mustUnderstand="1" xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd">
              <UsernameToken>
                <Username>${escapeXml(username)}</Username>
                <Password Type="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest">$digestB64</Password>
                <Nonce EncodingType="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary">$nonceB64</Nonce>
                <Created xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd">$created</Created>
              </UsernameToken>
            </Security>
        """.trimIndent()
    }

    private fun sendSoap(
        host: String,
        port: Int,
        path: String,
        username: String,
        password: String,
        bodyContent: String
    ): Boolean {
        if (host.isBlank()) return false
        val safePort = if (port in 1..65535) port else 80
        val endpoint = "http://$host:$safePort$path"
        val envelope = """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">
              <s:Header>
                ${buildSecurityHeader(username, password)}
              </s:Header>
              <s:Body>
                $bodyContent
              </s:Body>
            </s:Envelope>
        """.trimIndent()

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 3000
                readTimeout = 3000
                doOutput = true
                setRequestProperty("Content-Type", "application/soap+xml; charset=utf-8")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(envelope) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (stream != null) {
                BufferedReader(InputStreamReader(stream)).use { it.readText() }
            }
            code in 200..299
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
