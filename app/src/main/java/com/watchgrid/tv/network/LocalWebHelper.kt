package com.watchgrid.tv.network

import com.watchgrid.tv.data.AppRepository
import com.watchgrid.tv.model.CameraItem
import com.watchgrid.tv.model.CameraProtocol
import com.watchgrid.tv.model.RtspTemplate
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

/**
 * Lightweight embedded HTTP server so users can open http://<TV-IP>:8080 from their phone
 * and add RTSP/NVR cameras easily without typing on a TV remote.
 */
class LocalWebHelper(
    private val repository: AppRepository,
    private val port: Int = 8080,
    private val onCameraAdded: () -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()
    @Volatile
    var isRunning = false
        private set

    fun getLocalIpAddress(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val ni = interfaces.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress ?: "127.0.0.1"
                    }
                }
            }
            "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }

    fun getServerUrl(): String = "http://${getLocalIpAddress()}:$port"

    fun start() {
        if (isRunning) return
        isRunning = true
        executor.execute {
            try {
                serverSocket = ServerSocket(port)
                while (isRunning) {
                    val client = serverSocket?.accept() ?: break
                    executor.execute { handleClient(client) }
                }
            } catch (_: Exception) {
                isRunning = false
            }
        }
    }

    fun stop() {
        isRunning = false
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0) ?: "GET"
            val path = parts.getOrNull(1) ?: "/"

            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }

            val body = if (contentLength > 0 && contentLength < 65536) {
                val chars = CharArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val r = reader.read(chars, readTotal, contentLength - readTotal)
                    if (r <= 0) break
                    readTotal += r
                }
                String(chars, 0, readTotal)
            } else ""

            val out = socket.getOutputStream()
            if (method == "POST" && path == "/add") {
                val params = parseForm(body)
                val name = params["name"].orEmpty().ifBlank { "Camera" }
                val proto = CameraProtocol.fromName(params["protocol"] ?: "RTSP")
                val host = params["host"].orEmpty().trim()
                val camPort = params["port"]?.toIntOrNull() ?: 554
                val user = params["user"].orEmpty()
                val pass = params["pass"].orEmpty()
                val ch = (params["channel"]?.toIntOrNull() ?: 1).coerceIn(1, 32)
                val count = (params["count"]?.toIntOrNull() ?: 1).coerceIn(1, 16)
                val template = RtspTemplate.fromName(params["template"] ?: "REALMONITOR")
                val customUrl = params["url"].orEmpty().trim()

                if (count > 1 && proto == CameraProtocol.RTSP && template != RtspTemplate.CUSTOM && host.isNotBlank()) {
                    val batch = (0 until count).map { i ->
                        CameraItem(
                            name = "$name ${ch + i}",
                            protocol = proto,
                            host = host,
                            port = camPort,
                            username = user,
                            password = pass,
                            channel = ch + i,
                            template = template
                        )
                    }
                    repository.addCameras(batch)
                } else {
                    repository.addCamera(
                        CameraItem(
                            name = name,
                            protocol = proto,
                            host = host,
                            port = camPort,
                            username = user,
                            password = pass,
                            channel = ch,
                            template = template,
                            customMainUrl = customUrl
                        )
                    )
                }
                onCameraAdded()
                sendHtml(out, buildPage("تمت الإضافة بنجاح على التلفاز! / Added to TV!"))
            } else {
                sendHtml(out, buildPage(null))
            }
        } catch (_: Exception) {
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun parseForm(body: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        body.split("&").forEach { pair ->
            val idx = pair.indexOf("=")
            if (idx > 0) {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                map[k] = v
            }
        }
        return map
    }

    private fun sendHtml(out: OutputStream, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        out.write(header)
        out.write(bytes)
        out.flush()
    }

    private fun buildPage(notice: String?): String {
        val count = repository.loadCameras().size
        val noticeHtml = if (notice != null) {
            "<div style='background:#064e3b;color:#34d399;padding:12px;border-radius:10px;margin-bottom:14px;font-weight:bold;'>$notice</div>"
        } else ""
        return """
            <!doctype html>
            <html dir="rtl" lang="ar">
            <head>
              <meta charset="utf-8"/>
              <meta name="viewport" content="width=device-width,initial-scale=1"/>
              <title>WatchGrid TV — Phone Setup</title>
              <style>
                body{font-family:system-ui,sans-serif;background:#0b1120;color:#f1f5f9;margin:0;padding:16px}
                .card{max-width:480px;margin:0 auto;background:#141d2e;border:1px solid #26344d;border-radius:14px;padding:18px}
                h1{font-size:20px;margin:0 0 6px;color:#22d3ee}
                label{display:block;font-size:13px;color:#94a3b8;margin:10px 0 4px}
                input,select{width:100%;box-sizing:border-box;padding:10px;border-radius:8px;border:1px solid #64748b;background:#0b1120;color:#f1f5f9;font-size:15px}
                button{width:100%;margin-top:16px;padding:12px;border:0;border-radius:10px;background:#06b6d4;color:#04131a;font-size:16px;font-weight:700}
                .row{display:flex;gap:10px}.row>div{flex:1}
                small{color:#94a3b8}
              </style>
            </head>
            <body>
              <div class="card">
                <h1>عين الحارس TV — WatchGrid</h1>
                <small>الكاميرات الحالية على التلفاز: $count</small>
                <br/><br/>
                $noticeHtml
                <form method="POST" action="/add">
                  <label>اسم الكاميرا / Camera Name</label>
                  <input name="name" placeholder="البوابة / Front Gate" required/>
                  <div class="row">
                    <div>
                      <label>البروتوكول / Protocol</label>
                      <select name="protocol">
                        <option value="RTSP">RTSP</option>
                        <option value="HLS">HLS (.m3u8)</option>
                        <option value="MJPEG">MJPEG</option>
                        <option value="HTTP">HTTP Video</option>
                      </select>
                    </div>
                    <div>
                      <label>القالب / Template</label>
                      <select name="template">
                        <option value="REALMONITOR">realmonitor</option>
                        <option value="STREAMING_CH">Streaming/Channels</option>
                        <option value="LIVE_SDP">live/ch</option>
                        <option value="CUSTOM">Custom URL</option>
                      </select>
                    </div>
                  </div>
                  <div class="row">
                    <div>
                      <label>IP / Host</label>
                      <input name="host" placeholder="192.168.1.100"/>
                    </div>
                    <div>
                      <label>Port</label>
                      <input name="port" value="554" type="number"/>
                    </div>
                  </div>
                  <div class="row">
                    <div>
                      <label>اسم المستخدم / User</label>
                      <input name="user" value="admin"/>
                    </div>
                    <div>
                      <label>كلمة المرور / Pass</label>
                      <input name="pass" type="password"/>
                    </div>
                  </div>
                  <div class="row">
                    <div>
                      <label>أول قناة / Channel</label>
                      <input name="channel" value="1" type="number" min="1" max="32"/>
                    </div>
                    <div>
                      <label>عدد القنوات (NVR)</label>
                      <input name="count" value="1" type="number" min="1" max="16"/>
                    </div>
                  </div>
                  <label>أو رابط مباشر (اختياري) / Direct URL (optional)</label>
                  <input name="url" placeholder="rtsp://user:pass@ip:554/..."/>
                  <button type="submit">إرسال إلى التلفاز / Send to TV</button>
                </form>
              </div>
            </body>
            </html>
        """.trimIndent()
    }
}
