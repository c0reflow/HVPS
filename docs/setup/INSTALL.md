# Reproduce the prototype

Run commands from the repository root. Node 22+, Python with the packages in backend/requirements.txt, JDK 17, Android SDK API 35 and build-tools 36.0.0 are required. The inspected runtime used Python CPU PyTorch; model dependencies are optional for classical matching.

```powershell
python -m venv backend/.venv
backend/.venv/Scripts/python.exe -m pip install -r backend/requirements.txt
$env:HVPS_PYTHON_BIN=(Resolve-Path backend/.venv/Scripts/python.exe).Path
node --version
```

Backend has no npm runtime dependencies; no node_modules installation is needed. Environment files are examples only; Node does not automatically load backend/.env.example.
Install reviewed model sources and weights as described in models/README.md. Initialize an authorized survey as described in datasets/README.md. No private dataset is bundled.

```powershell
# Local QA only
./start-prototype.ps1 -DatasetDir 'D:/my-authorized-survey'
# Phone and computer on the same trusted Wi-Fi, substitute actual private IPv4
./start-prototype.ps1 -LanAddress 192.168.1.20 -DatasetDir 'D:/my-authorized-survey'
```

Set the matching origin in Android Menu > Backend address. Allow model warmup before scanning. The server defaults to a 15-second execution deadline with a separate 60-second startup deadline. The Android recognition read timeout is 45 seconds. A crowded queue or startup may still time out; retry after warmup. No public deployment is configured.

Normal Android build, on a connected machine with the pinned dependencies:

```powershell
cd android
./gradlew.bat --no-daemon :app:assembleDebug
```

The verified low-memory fallback reuses Gradle 8.13's bundled Kotlin compiler and local Android SDK:

```powershell
$env:JAVA_HOME='C:/Program Files/Microsoft/jdk-17.0.20.101-hotspot'
$env:ANDROID_HOME='C:/Android/Sdk'
./build-offline.ps1
```

Those two paths are examples; use your installed JDK/SDK. The fallback requires existing Gradle/AGP artifacts in the local cache and is not a promise of an offline fresh installation. See DEPENDENCY_RECOVERY.md for manual connected dependency recovery. Do not delete existing caches or APKs.

The current APK uses platform camera, native Canvas maps, raw OSM pedestrian graph and portable relative flow. It does not use unavailable CameraX/MapLibre/OpenCV Android AARs.
