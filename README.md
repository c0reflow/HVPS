# HVPS Prototype 1

Native Android camera HUD with GPS and heading, destination selection, walking directions over a downloaded OSM street graph, recognized landmark vicinity, foreground live sharing and relative camera tracking.

## Build

The normal pinned Android project is in frontend + app. With complete dependency caches, build it with the Gradle wrapper and JDK 17.

The current host lost several Kotlin cache artifacts after Phase 0. To build from its installed Gradle distribution without downloads, run from this repository in PowerShell.

```powershell
./build-offline.ps1
```

This fallback compiles sources using Gradle 8.13's bundled Kotlin 2.0.21 compiler, then invokes the existing Android Gradle plugin and local AAPT2 to assemble the APK. Normal project plugin versions remain pinned. The output is frontend + app/app/build/outputs/apk/debug/app-debug.apk.

## Backend

Use Node 22+ and the existing Python OpenCV environment. From this repository on this computer, the following preserves Antigravity's existing surveyed images outside Git.

```powershell
$env:HVPS_PYTHON_BIN=(Resolve-Path ../hvps-antigravity/backend/.venv/Scripts/python.exe).Path
$env:HVPS_DATASET_DIR=(Resolve-Path ../hvps-antigravity/backend/data/survey).Path
$env:HOST='0.0.0.0'
$env:PORT='8080'
# Set this to this computer's actual private LAN IPv4 address.
$env:HVPS_PUBLIC_ORIGIN='http://YOUR-LAN-IP:8080'
node ./run-pilot.mjs
```

For another computer, configure HVPS_DATASET_DIR to its surveyed dataset and HVPS_PYTHON_BIN to a Python environment containing opencv-python-headless and numpy. Learned matchers additionally require the backend's documented model environment. Read backend/INTEGRATION_GUIDE.md and backend/MANUAL_QA.md. Without reference data the runtime returns no_match and unknown. Synthetic fixtures are restricted to tests.

## Phone demo

1. Install the APK and allow camera/location permissions.
2. In Menu, set Backend address to the host's private LAN URL and use Check backend connection.
3. Open Localization settings to choose GPS-assisted or visual-only recognition.
4. Capture a surveyed landmark. Progress, cancellation and retry are available. Inspect Last visual result for uncertainty and candidate information.
5. Open the full map, long-press a destination or enter coordinates. Preload the small area around the map center to enable offline streets and local walking routes.
6. Return to Camera to follow the heading-relative marker. Route notices use the downloaded walking graph. Beyond its coverage the app displays direct bearing.
7. Start sharing only after consent. Send the viewer link from Menu and revoke it after the demo.

The default map center is a browsing starting point. GPS position is absent until an actual fix arrives. A recognized reference marker remains separate from the phone's GPS fix. Relative camera flow has unknown metric scale.

## Verification

```powershell
node --test backend/api/server.test.mjs checks/pilot-startup.mjs
./backend/.venv/Scripts/python.exe -m unittest discover -s backend/positioning -p test_positioning.py -v
```

Java regression sources in frontend + app/checks cover walking geometry, OSM access restrictions, optical flow and Android decision policy. AndroidClientChecks and VisualContractChecks additionally require a JVM org.json implementation to execute outside Android.

See FINAL_REPORT.md for executed tests, delivery limits and remaining physical-device acceptance.
