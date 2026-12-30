package com.watchgrid.tv.data

import android.content.Context
import android.graphics.Bitmap
import com.watchgrid.tv.model.AlarmEvent
import com.watchgrid.tv.model.AlarmSeverity
import com.watchgrid.tv.model.AppSettings
import com.watchgrid.tv.model.CameraItem
import com.watchgrid.tv.model.CameraProtocol
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AppRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("watchgrid_tv_prefs", Context.MODE_PRIVATE)
    private val listeners = mutableListOf<() -> Unit>()

    val snapshotsDir: File
        get() = File(context.filesDir, "snapshots").apply { if (!exists()) mkdirs() }

    val backupsDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "backups").apply {
            if (!exists()) mkdirs()
        }

    fun addChangeListener(listener: () -> Unit) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeChangeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyChanged() {
        listeners.toList().forEach { it.invoke() }
    }

    fun loadSettings(): AppSettings {
        val raw = prefs.getString("settings_json", null) ?: return AppSettings()
        return try {
            AppSettings.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            AppSettings()
        }
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit().putString("settings_json", settings.toJson().toString()).apply()
        notifyChanged()
    }

    fun loadCameras(): MutableList<CameraItem> {
        val raw = prefs.getString("cameras_json", null)
        if (raw == null) {
            val defaults = createStarterDemoCameras()
            saveCameras(defaults)
            return defaults
        }
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<CameraItem>()
            for (i in 0 until arr.length()) {
                list.add(CameraItem.fromJson(arr.getJSONObject(i)))
            }
            list
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun saveCameras(cameras: List<CameraItem>) {
        val arr = JSONArray()
        cameras.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("cameras_json", arr.toString()).apply()
        notifyChanged()
    }

    fun addCamera(camera: CameraItem) {
        val list = loadCameras()
        list.add(camera)
        saveCameras(list)
    }

    fun addCameras(newCameras: List<CameraItem>) {
        val list = loadCameras()
        list.addAll(newCameras)
        saveCameras(list)
    }

    fun updateCamera(camera: CameraItem) {
        val list = loadCameras()
        val idx = list.indexOfFirst { it.id == camera.id }
        if (idx >= 0) {
            list[idx] = camera
            saveCameras(list)
        }
    }

    fun deleteCamera(cameraId: String) {
        val list = loadCameras().filter { it.id != cameraId }
        saveCameras(list)
    }

    fun moveCamera(cameraId: String, direction: Int) {
        val list = loadCameras()
        val idx = list.indexOfFirst { it.id == cameraId }
        val target = idx + direction
        if (idx >= 0 && target in list.indices) {
            val item = list.removeAt(idx)
            list.add(target, item)
            saveCameras(list)
        }
    }

    fun removeDemoCameras() {
        val list = loadCameras().filter { it.protocol != CameraProtocol.DEMO }
        saveCameras(list)
    }

    fun restoreDemoCameras() {
        val list = loadCameras()
        val hasDemo = list.any { it.protocol == CameraProtocol.DEMO }
        if (!hasDemo) {
            list.addAll(createStarterDemoCameras())
            saveCameras(list)
        }
    }

    private fun createStarterDemoCameras(): MutableList<CameraItem> {
        val isEn = loadSettings().language == "en"
        return mutableListOf(
            CameraItem(
                name = if (isEn) "Main Entrance (Demo)" else "المدخل الرئيسي (معاينة)",
                protocol = CameraProtocol.DEMO,
                channel = 1,
                demoScene = 0
            ),
            CameraItem(
                name = if (isEn) "Parking Lot (Demo)" else "موقف السيارات (معاينة)",
                protocol = CameraProtocol.DEMO,
                channel = 2,
                demoScene = 1
            ),
            CameraItem(
                name = if (isEn) "Back Garden (Demo)" else "الحديقة الخلفية (معاينة)",
                protocol = CameraProtocol.DEMO,
                channel = 3,
                demoScene = 2
            ),
            CameraItem(
                name = if (isEn) "Storage Hall (Demo)" else "المستودع (معاينة)",
                protocol = CameraProtocol.DEMO,
                channel = 4,
                demoScene = 3
            )
        )
    }

    fun loadAlarms(): MutableList<AlarmEvent> {
        val raw = prefs.getString("alarms_json", null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<AlarmEvent>()
            for (i in 0 until arr.length()) {
                list.add(AlarmEvent.fromJson(arr.getJSONObject(i)))
            }
            list
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun logAlarm(cameraName: String, message: String, severity: AlarmSeverity = AlarmSeverity.INFO) {
        val settings = loadSettings()
        if (!settings.alarmArmed && severity == AlarmSeverity.ALERT) return
        val list = loadAlarms()
        list.add(0, AlarmEvent(System.currentTimeMillis(), cameraName, message, severity))
        while (list.size > 150) list.removeAt(list.lastIndex)
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("alarms_json", arr.toString()).apply()
    }

    fun clearAlarms() {
        prefs.edit().remove("alarms_json").apply()
    }

    fun saveSnapshot(cameraName: String, bitmap: Bitmap): File? {
        return try {
            val safeName = cameraName.replace(Regex("[^a-zA-Z0-9\u0600-\u06FF_-]"), "_").take(24)
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(snapshotsDir, "SNAP_${safeName}_$ts.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
            }
            file
        } catch (_: Exception) {
            null
        }
    }

    fun listSnapshots(): List<File> {
        return snapshotsDir.listFiles { f ->
            f.isFile && (f.name.endsWith(".png", true) || f.name.endsWith(".jpg", true))
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun clearCache(): Long {
        var bytes = 0L
        context.cacheDir.walkBottomUp().forEach {
            if (it != context.cacheDir) {
                bytes += it.length()
                it.delete()
            }
        }
        return bytes
    }

    fun exportConfigJson(): String {
        val root = JSONObject()
        val cams = JSONArray()
        loadCameras().forEach { cams.put(it.toJson()) }
        root.put("app", "WatchGridTV")
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("settings", loadSettings().toJson())
        root.put("cameras", cams)
        return root.toString(2)
    }

    fun saveBackupFile(): File? {
        return try {
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val f = File(backupsDir, "watchgrid_backup_$ts.json")
            f.writeText(exportConfigJson(), Charsets.UTF_8)
            f
        } catch (_: Exception) {
            null
        }
    }

    fun importConfigJson(jsonText: String): Int {
        val root = JSONObject(jsonText)
        val arr = root.getJSONArray("cameras")
        val imported = mutableListOf<CameraItem>()
        for (i in 0 until arr.length()) {
            imported.add(CameraItem.fromJson(arr.getJSONObject(i)))
        }
        if (root.has("settings")) {
            saveSettings(AppSettings.fromJson(root.getJSONObject("settings")))
        }
        saveCameras(imported)
        return imported.size
    }
}
