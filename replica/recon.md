# WatchGrid TV (عين الحارس TV) — Clean-Room Recon & Architecture

## Goal
Build a native Android TV APK (`com.watchgrid.tv`) providing the core CCTV surveillance viewing, multi-camera grid, PTZ control, snapshot/playback, alarm status, and settings experience—designed from the ground up for TV remote (D-Pad) control, 10-foot readability, and bilingual Arabic (RTL) + English UI.

## Key User Pain Points Addressed (from public store feedback)
1. **Unstable connections & buffering**: Uses RTSP-over-TCP by default with configurable automatic reconnect and clear live connection state indicators per tile.
2. **Painful TV setup / adding cameras**: Includes an NVR multi-channel quick wizard (adds 4/8/16 channels in one tap), ONVIF LAN auto-discovery, AND a built-in local Wi-Fi web setup helper (`http://<tv-ip>:8080`) so users can add cameras from their phone.
3. **Difficult navigation on TV**: Every control has large targets, high-contrast cyan focus rings, and D-Pad shortcuts (OK to expand fullscreen, Left/Right to switch channels, Back to return to grid).
4. **No out-of-the-box preview**: Ships with optional offline Demo CCTV feeds so users can test 1×1, 2×2, 3×3, and 4×4 layouts immediately before configuring real IP cameras.

## Screens (Android TV Navigation)
1. **Live View (البث المباشر)**: Split grid (`1×1`, `2×2`, `3×3`, `4×4`), Auto-Tour cycle, Fullscreen viewer, Stream quality toggle (Main/Sub), Audio mute, Snapshot capture.
2. **Devices & Cameras (الأجهزة والكاميرات)**: Saved cameras list, Add/Edit camera wizard, Quick NVR Multi-Channel import, ONVIF LAN Scanner, Phone Web Setup Server toggle.
3. **PTZ Control (التحكم بالكاميرا)**: Focused live view with D-Pad mapped to ONVIF Pan/Tilt, Zoom In/Out, Speed selector, Presets 1–4.
4. **Snapshots & Playback (اللقطات والتسجيلات)**: Local snapshot gallery with fullscreen viewer and delete action, plus direct NVR RTSP playback launcher.
5. **Alarms & Events (التنبيهات والسجل)**: Arm/Disarm monitoring switch, real-time camera offline/reconnect event log.
6. **Settings (الإعدادات)**: Language (العربية/English), Default Grid, RTSP Transport (TCP/UDP), Decoder Mode, Auto-Reconnect Interval, Tour Interval, 4-digit PIN Lock, Clear Cache, JSON Export/Import.

## Out of Scope
- Proprietary vendor cloud P2P relay servers (requires vendor private SDK/credentials). Users connect directly via standard RTSP/HTTP/MJPEG/HLS on LAN, VPN, or DDNS.
