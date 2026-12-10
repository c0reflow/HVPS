# HVPS Physical Device & Emulator Test Guide

## 1. Backend Startup (Host)
```powershell
cd C:\Users\m0ini\Documents\Codex\2026-12-10\hvps-phase-0-rapid-environment-initialization-3\hvps-antigravity\backend
$env:HOST="0.0.0.0"
$env:PORT="8080"
$env:HVPS_PUBLIC_ORIGIN="http://<HOST-LAN-IP>:8080"
npm start
```
- **Android Emulator URL:** `http://10.0.2.2:8080`
- **Physical Phone URL (same Wi-Fi/LAN):** `http://<HOST-LAN-IP>:8080`

## 2. APK Installation
```powershell
adb install -r "C:\Users\m0ini\Documents\Codex\2026-12-10\hvps-phase-0-rapid-environment-initialization-3\hvps-antigravity-android\frontend + app\app\build\outputs\apk\debug\app-debug.apk"
```

## 3. Demonstration Workflow
1. Upload 1+ reference images per landmark via `http://127.0.0.1:8080/admin`.
2. Open HVPS on the phone, grant Camera & Location permissions, and set the server URL.
3. Tap **Scan** (GPS-assisted or visual-only) to verify `MATCHED` / `UNCERTAIN` / `NO_MATCH` / `GPS_CONFLICT`.
4. Select a destination and tap **Start** to verify direction arrow, distance, and offline street map.

*Note: Physical-device field testing has not yet been executed by Antigravity.*
