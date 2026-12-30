package com.watchgrid.tv.util

object Strings {
    private var isEn = false

    fun setLanguage(lang: String) {
        isEn = lang.equals("en", ignoreCase = true)
    }

    fun isArabic(): Boolean = !isEn

    fun t(ar: String, en: String): String = if (isEn) en else ar

    val appTitle get() = t("عين الحارس TV", "WatchGrid TV")
    val appSubtitle get() = t("مراقبة الكاميرات • RTSP / ONVIF", "CCTV • RTSP / ONVIF")

    // Nav
    val navLive get() = t("البث المباشر", "Live View")
    val navDevices get() = t("الكاميرات", "Devices")
    val navPtz get() = t("تحكم PTZ", "PTZ Control")
    val navPlayback get() = t("اللقطات والتسجيل", "Snapshots & Playback")
    val navAlarms get() = t("التنبيهات", "Alarms & Log")
    val navSettings get() = t("الإعدادات", "Settings")

    // Live controls
    val grid1 get() = "1×1"
    val grid4 get() = "2×2"
    val grid9 get() = "3×3"
    val grid16 get() = "4×4"
    val tourOn get() = t("تدوير تلقائي: يعمل", "Tour: ON")
    val tourOff get() = t("تدوير تلقائي", "Auto Tour")
    val qualitySub get() = t("جودة فرعية (سلس)", "Sub (SD)")
    val qualityMain get() = t("جودة عالية HD", "Main (HD)")
    val muted get() = t("صامت", "Muted")
    val audioOn get() = t("الصوت يعمل", "Audio ON")
    val snapshot get() = t("لقطة شاشة", "Snapshot")
    val retryAll get() = t("إعادة الاتصال", "Reconnect")
    val prevPage get() = t("السابق", "Prev")
    val nextPage get() = t("التالي", "Next")
    val backToGrid get() = t("العودة للشبكة", "Back to Grid")
    val liveBadge get() = t("مباشر", "LIVE")
    val connectingBadge get() = t("جاري الاتصال...", "CONNECTING...")
    val retryingBadge get() = t("إعادة محاولة...", "RETRYING...")
    val offlineBadge get() = t("غير متصل", "OFFLINE")
    val demoBadge get() = t("معاينة", "DEMO")
    val snapshotSaved get() = t("تم حفظ اللقطة بنجاح", "Snapshot saved")
    val snapshotFailed get() = t("تعذر التقاط الصورة", "Snapshot failed")
    val noCamerasTitle get() = t("لا توجد كاميرات مضافة", "No cameras added yet")
    val noCamerasDesc get() = t("انتقل إلى قسم الكاميرات لإضافة كاميرا RTSP أو البحث في الشبكة أو إضافة عبر الهاتف.", "Go to Devices to add an RTSP camera, scan your LAN, or use the Phone Web Helper.")
    val fullscreenHint get() = t("يمين/يسار لتبديل الكاميرا • OK للتصوير • رجوع للشبكة", "Left/Right switch camera • OK snapshot • Back for grid")

    // Devices
    val addCamera get() = t("+ إضافة كاميرا", "+ Add Camera")
    val addNvr get() = t("+ إضافة NVR متعدد القنوات", "+ Quick NVR (4/8/16)")
    val scanLan get() = t("بحث تلقائي في الشبكة", "Scan LAN (ONVIF)")
    val phoneHelperStart get() = t("تشغيل الإضافة عبر الهاتف", "Start Phone Helper")
    val phoneHelperStop get() = t("إيقاف خادم الهاتف", "Stop Phone Helper")
    val restoreDemos get() = t("إضافة كاميرات تجريبية", "Add Demo Feeds")
    val removeDemos get() = t("حذف المعاينة التجريبية", "Remove Demos")
    val edit get() = t("تعديل", "Edit")
    val delete get() = t("حذف", "Delete")
    val view get() = t("عرض", "View")
    val save get() = t("حفظ", "Save")
    val cancel get() = t("إلغاء", "Cancel")
    val scanningLan get() = t("جاري البحث عن الكاميرات على الشبكة المحلية...", "Scanning local network for ONVIF cameras...")
    val noDevicesFound get() = t("لم يتم العثور على كاميرات ONVIF. تأكد أن التلفاز والكاميرات على نفس الشبكة.", "No ONVIF cameras found. Ensure TV and cameras are on the same Wi-Fi/LAN.")
    val foundDevices get() = t("تم العثور على الأجهزة التالية:", "Discovered devices:")
    val addSelected get() = t("إضافة", "Add")

    // PTZ
    val ptzTitle get() = t("التحكم في الكاميرا المتحركة (PTZ)", "PTZ Camera Control")
    val ptzHint get() = t("استخدم أسهم الريموت أو الأزرار لتحريك الكاميرا", "Use buttons or remote arrows to control camera")
    val ptzUp get() = t("▲ أعلى", "▲ UP")
    val ptzDown get() = t("▼ أسفل", "▼ DOWN")
    val ptzLeft get() = t("◀ يسار", "◀ LEFT")
    val ptzRight get() = t("▶ يمين", "▶ RIGHT")
    val ptzStop get() = t("■ إيقاف", "■ STOP")
    val zoomIn get() = t("+ تقريب", "+ Zoom In")
    val zoomOut get() = t("- إبعاد", "- Zoom Out")
    val preset get() = t("موضع", "Preset")
    val ptzSent get() = t("تم إرسال أمر PTZ", "PTZ command sent")
    val ptzDemoNote get() = t("وضع المعاينة: اختر كاميرا IP حقيقية مع دعم ONVIF لإرسال الأوامر الفعلية.", "Demo mode: select a real ONVIF IP camera to send hardware commands.")

    // Playback / Snapshots
    val snapshotsTitle get() = t("معرض اللقطات المحفوظة", "Saved Snapshots")
    val noSnapshots get() = t("لا توجد لقطات بعد. افتح البث المباشر واضغط (لقطة شاشة).", "No snapshots yet. Open Live View and press Snapshot.")
    val playbackLauncher get() = t("تشغيل تسجيل NVR عن بُعد", "Open Remote NVR Playback")
    val openStream get() = t("تشغيل", "Play")

    // Alarms
    val alarmArmed get() = t("نظام التنبيهات: مُفعّل", "Alerts: ARMED")
    val alarmDisarmed get() = t("نظام التنبيهات: متوقف", "Alerts: DISARMED")
    val clearLog get() = t("مسح السجل", "Clear Log")
    val noAlarms get() = t("لا توجد تنبيهات مسجلة حتى الآن.", "No events logged yet.")

    // Settings
    val langSetting get() = t("لغة التطبيق", "Language")
    val defaultGridSetting get() = t("الشبكة الافتراضية", "Default Grid")
    val transportSetting get() = t("بروتوكول RTSP", "RTSP Transport")
    val decoderSetting get() = t("فك ترميز الفيديو", "Video Decoder")
    val hwDecode get() = t("عتادي (Hardware)", "Hardware")
    val swDecode get() = t("توافقي (Fallback)", "Compatible / SW")
    val reconnectSetting get() = t("مهلة إعادة الاتصال", "Auto-Reconnect Delay")
    val tourSetting get() = t("مدة التدوير التلقائي", "Tour Cycle Duration")
    val pinSetting get() = t("قفل التطبيق بكلمة مرور (PIN)", "App PIN Lock")
    val pinEnabled get() = t("مُفعّل", "Enabled")
    val pinDisabled get() = t("غير مُفعّل", "Disabled")
    val clearCache get() = t("مسح الذاكرة المؤقتة", "Clear Cache")
    val exportBackup get() = t("نسخ احتياطي (JSON)", "Backup Config (JSON)")
    val importBackup get() = t("استعادة من نص JSON", "Restore Config (JSON)")
    val enterPin get() = t("أدخل رمز PIN للفتح", "Enter PIN to Unlock")
    val wrongPin get() = t("الرمز غير صحيح", "Incorrect PIN")
    val unlock get() = t("فتح", "Unlock")
}
