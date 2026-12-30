package com.watchgrid.tv.model

import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID

enum class CameraProtocol {
    RTSP,
    HLS,
    HTTP,
    MJPEG,
    DEMO;

    companion object {
        fun fromName(name: String?): CameraProtocol =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: RTSP
    }
}

enum class RtspTemplate(val labelAr: String, val labelEn: String) {
    REALMONITOR("NVR / DVR (realmonitor)", "NVR / DVR (realmonitor)"),
    STREAMING_CH("IP / NVR (Streaming/Channels)", "IP / NVR (Streaming/Channels)"),
    LIVE_SDP("عام (live/ch)", "Generic (live/ch)"),
    CUSTOM("رابط RTSP مخصص", "Custom RTSP URL");

    companion object {
        fun fromName(name: String?): RtspTemplate =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: REALMONITOR
    }
}

enum class StreamQuality {
    MAIN, SUB;

    companion object {
        fun fromName(name: String?): StreamQuality =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: SUB
    }
}

data class CameraItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: CameraProtocol = CameraProtocol.RTSP,
    val host: String = "",
    val port: Int = 554,
    val onvifPort: Int = 80,
    val username: String = "",
    val password: String = "",
    val channel: Int = 1,
    val template: RtspTemplate = RtspTemplate.REALMONITOR,
    val customMainUrl: String = "",
    val customSubUrl: String = "",
    val ptzEnabled: Boolean = true,
    val demoScene: Int = 0
) {
    fun buildStreamUrl(quality: StreamQuality): String {
        if (protocol == CameraProtocol.DEMO) return "demo://$demoScene"
        if (protocol == CameraProtocol.HLS || protocol == CameraProtocol.HTTP || protocol == CameraProtocol.MJPEG) {
            return if (quality == StreamQuality.MAIN || customSubUrl.isBlank()) {
                customMainUrl.trim()
            } else {
                customSubUrl.trim()
            }
        }
        if (template == RtspTemplate.CUSTOM) {
            return if (quality == StreamQuality.MAIN || customSubUrl.isBlank()) {
                customMainUrl.trim()
            } else {
                customSubUrl.trim()
            }
        }

        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return customMainUrl.trim()
        val auth = if (username.isNotBlank()) {
            val u = encodeUserInfo(username)
            val p = encodeUserInfo(password)
            if (p.isNotEmpty()) "$u:$p@" else "$u@"
        } else {
            ""
        }
        val safePort = if (port in 1..65535) port else 554
        val subtype = if (quality == StreamQuality.MAIN) 0 else 1
        val chStream = channel * 100 + if (quality == StreamQuality.MAIN) 1 else 2

        return when (template) {
            RtspTemplate.REALMONITOR ->
                "rtsp://$auth$cleanHost:$safePort/cam/realmonitor?channel=$channel&subtype=$subtype"
            RtspTemplate.STREAMING_CH ->
                "rtsp://$auth$cleanHost:$safePort/Streaming/Channels/$chStream"
            RtspTemplate.LIVE_SDP ->
                "rtsp://$auth$cleanHost:$safePort/live/ch${channel}_$subtype"
            RtspTemplate.CUSTOM -> customMainUrl.trim()
        }
    }

    fun buildPlaybackUrl(startIso: String, endIso: String): String {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return customMainUrl.trim()
        val auth = if (username.isNotBlank()) {
            val u = encodeUserInfo(username)
            val p = encodeUserInfo(password)
            if (p.isNotEmpty()) "$u:$p@" else "$u@"
        } else ""
        val safePort = if (port in 1..65535) port else 554
        return when (template) {
            RtspTemplate.REALMONITOR ->
                "rtsp://$auth$cleanHost:$safePort/cam/playback?channel=$channel&starttime=$startIso&endtime=$endIso"
            RtspTemplate.STREAMING_CH ->
                "rtsp://$auth$cleanHost:$safePort/Streaming/tracks/${channel}01?starttime=${startIso}z&endtime=${endIso}z"
            else -> buildStreamUrl(StreamQuality.MAIN)
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("protocol", protocol.name)
        put("host", host)
        put("port", port)
        put("onvifPort", onvifPort)
        put("username", username)
        put("password", password)
        put("channel", channel)
        put("template", template.name)
        put("customMainUrl", customMainUrl)
        put("customSubUrl", customSubUrl)
        put("ptzEnabled", ptzEnabled)
        put("demoScene", demoScene)
    }

    companion object {
        private fun encodeUserInfo(value: String): String {
            return try {
                URLEncoder.encode(value, "UTF-8").replace("+", "%20")
            } catch (_: Exception) {
                value
            }
        }

        fun fromJson(obj: JSONObject): CameraItem = CameraItem(
            id = obj.optString("id", UUID.randomUUID().toString()),
            name = obj.optString("name", "Camera"),
            protocol = CameraProtocol.fromName(obj.optString("protocol")),
            host = obj.optString("host", ""),
            port = obj.optInt("port", 554),
            onvifPort = obj.optInt("onvifPort", 80),
            username = obj.optString("username", ""),
            password = obj.optString("password", ""),
            channel = obj.optInt("channel", 1),
            template = RtspTemplate.fromName(obj.optString("template")),
            customMainUrl = obj.optString("customMainUrl", ""),
            customSubUrl = obj.optString("customSubUrl", ""),
            ptzEnabled = obj.optBoolean("ptzEnabled", true),
            demoScene = obj.optInt("demoScene", 0)
        )
    }
}

enum class AlarmSeverity {
    INFO, WARNING, ALERT
}

data class AlarmEvent(
    val timestampMs: Long,
    val cameraName: String,
    val message: String,
    val severity: AlarmSeverity
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("ts", timestampMs)
        put("cam", cameraName)
        put("msg", message)
        put("sev", severity.name)
    }

    companion object {
        fun fromJson(obj: JSONObject): AlarmEvent = AlarmEvent(
            timestampMs = obj.optLong("ts", System.currentTimeMillis()),
            cameraName = obj.optString("cam", ""),
            message = obj.optString("msg", ""),
            severity = try {
                AlarmSeverity.valueOf(obj.optString("sev", "INFO"))
            } catch (_: Exception) {
                AlarmSeverity.INFO
            }
        )
    }
}

data class AppSettings(
    val language: String = "ar",
    val defaultGrid: Int = 4, // 1, 4, 9, 16
    val rtspUseTcp: Boolean = true,
    val hardwareDecode: Boolean = true,
    val reconnectSeconds: Int = 8,
    val tourSeconds: Int = 12,
    val muted: Boolean = true,
    val alarmArmed: Boolean = true,
    val pinCode: String = "", // empty means unlocked
    val defaultQuality: StreamQuality = StreamQuality.SUB
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("language", language)
        put("defaultGrid", defaultGrid)
        put("rtspUseTcp", rtspUseTcp)
        put("hardwareDecode", hardwareDecode)
        put("reconnectSeconds", reconnectSeconds)
        put("tourSeconds", tourSeconds)
        put("muted", muted)
        put("alarmArmed", alarmArmed)
        put("pinCode", pinCode)
        put("defaultQuality", defaultQuality.name)
    }

    companion object {
        fun fromJson(obj: JSONObject): AppSettings = AppSettings(
            language = obj.optString("language", "ar"),
            defaultGrid = obj.optInt("defaultGrid", 4).let { if (it in listOf(1, 4, 9, 16)) it else 4 },
            rtspUseTcp = obj.optBoolean("rtspUseTcp", true),
            hardwareDecode = obj.optBoolean("hardwareDecode", true),
            reconnectSeconds = obj.optInt("reconnectSeconds", 8).coerceIn(3, 60),
            tourSeconds = obj.optInt("tourSeconds", 12).coerceIn(5, 120),
            muted = obj.optBoolean("muted", true),
            alarmArmed = obj.optBoolean("alarmArmed", true),
            pinCode = obj.optString("pinCode", ""),
            defaultQuality = StreamQuality.fromName(obj.optString("defaultQuality", "SUB"))
        )
    }
}
