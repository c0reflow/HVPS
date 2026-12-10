# HVPS Prototype 1 delivery candidate

Android source is on phase0/codex. Backend commits through aac16a8 are integrated. Antigravity's separate worktree and uncommitted survey data were preserved. Messages through A-010 were read and acknowledged. Production hybrid response wiring was requested in C-007 and C-008 and has no published follow-up at this report.

## APK and build

The delivered APK is ../outputs/HVPS-Prototype1.apk relative to this repository.

- Package bd.hvps.app, version 0.1, minimum Android API 23, target API 35.
- File size 1,009,908 bytes.
- SHA-256 A4E3B40C2CC5436A4950296CC7524FAF57F419770E1C82B1CC4A233CF5345DA2.
- build-offline.ps1 compiled Java and Kotlin sources and Android assembleDebug passed in 1m 28s for the packaging stage.
- Android apksigner verification passed using v1 and v2 debug signatures.
- APK DEX contents include MainActivity, VisualResult, RelativeTracker and ScanCancellation.
- aapt verified the launchable MainActivity and SDK declarations.

The original Gradle build could configure but failed to find Kotlin 2.2.21 runtime and annotations artifacts that had been removed from the host cache. Maven DNS is unavailable. The isolated build script uses Gradle 8.13's installed Kotlin 2.0.21 compiler/runtime and the existing Android packager. The normal project's pinned plugin versions remain intact.

## Feature status

| Area | Implemented behavior | Acceptance remaining |
|---|---|---|
| Native camera HUD | Portrait camera, charcoal status panels, heading marker, bottom controls, permission fallback | Physical camera lifecycle, daylight readability and screen insets |
| Movable minimap | Drag and corner snapping, saved position, tap expansion, OSM attribution | Small-screen touch testing |
| Full map | Pan, pinch zoom, coordinate entry, long-press destination, recenter | Field map coverage |
| Online map | OSM visible tiles and an optional MapLibre GL JS WebView with labelled flat-map tilt | CDN/WebGL validation on phone; MapLibre Native dependency |
| Offline map | Selected small OSM street region, persisted bounds, atomic activation, progress/storage display and removal | Real download followed by airplane-mode restart |
| Street routing | Local pedestrian graph, restricted-access/barrier rejection, route polyline and bearing-based notices; direct bearing outside graph | Real walking-route safety and coverage |
| GPS and heading | Reported fix accuracy and age, jump rejection, rotation-vector heading with declination, gyro prediction | Sensor calibration, approximate-permission handling and real GPS comparison |
| Visual recognition | Camera JPEG compression, real v1 API transport, progress, cancel, retry and connection errors | Captures against surveyed landmarks on the test phone |
| Hybrid decisions | Adapter supports MATCHED, UNCERTAIN, NO_MATCH, GPS_CONFLICT and INSUFFICIENT_REFERENCE_DATA; malformed matches fail conservatively | Compact production decision fields from backend |
| GPS-assisted settings | Persistent toggle, visual-only GPS omission, initial radius max(100,2*accuracy), fresh GPS inputs | Server expansion/candidate fields supplied by production endpoint |
| Landmark display | Recognized reference marker and uncertainty remain separate from GPS; address lookup uses backend | Actual held-out landmark/address field acceptance |
| Live sharing | Consent, foreground position updates, expiring viewer link, revoke | Second physical device and pause/resume checks |
| Relative tracking | Portable Shi-Tomasi, pyramidal LK, forward-backward checks, keyframes and loss status; unknown metric scale | Real camera motion, occlusion, timing and power measurements |
| IMU integration | Gyro/rotation-vector heading, accelerometer sanity checks and hardware step detector; assumed 0.7 m stride with growing uncertainty | Phone-specific step calibration and drift |
| Offline visual relocalization | Relative keyframe recovery is implemented | Geographic offline relocalization, reference package and native OpenCV pose processing |

The v1 endpoint currently executes its SIFT-based matching path and adaptive geographical retrieval. XFeat, MixVPR and the explicit hybrid decision engine are present in the backend source, but their complete production endpoint wiring remains an Antigravity dependency. Android accepts the future decision fields while retaining v1 compatibility.

CameraX, MapLibre Native and OpenCV Android artifacts are absent from the current cache. The APK uses the existing platform camera and OSM renderer, with optional online MapLibre GL JS. Relative camera flow is a portable frontend, without Essential Matrix camera-pose estimation. It never supplies metric displacement.

## Executed regression checks

| Check | Actual result |
|---|---|
| Node backend suite plus pilot startup | 12 passed, 0 failed |
| Python positioning reference suite | 7 passed, 0 failed |
| Java walking geometry/graph checks | 8 passed |
| Java OSM reader/access checks | 7 passed |
| Java relative-flow checks | 7 passed |
| Compiled Android localization policy and cancellation checks | 17 passed |
| Offline build, signature and package checks | Passed |

Node checks exercised real local HTTP services using synthetic image fixtures, sharing creation/update/revoke/expiry, address lookup, invalid input, timeout, admin dataset operations and empty-survey startup. The Python and camera-flow tests use synthetic inputs. These results establish engineering regressions, without a physical positioning or competition-readiness claim.

VisualPolicyChecks invokes the compiled Android policy and cancellation classes on the JVM with the Android SDK type stubs. The additional AndroidClientChecks and VisualContractChecks sources require a real JVM org.json implementation, which is no longer cached, and were not executed in this resume session. The phone's Android JSON parsing and UI lifecycle therefore remain device-test items.

## Startup and demonstration

README.md contains the offline build command, LAN backend startup using the existing Antigravity survey directory, phone configuration and demonstration steps. backend/INTEGRATION_GUIDE.md and backend/MANUAL_QA.md provide the backend details. Use the host's actual LAN address in the Android menu. The loopback address on the phone refers to the phone itself.

No survey images or credentials were copied into Git. No synthetic data is selected by the pilot runtime. Recognition without a real survey returns no_match or unknown.

## Human acceptance gates

No USB device was listed by adb devices -l. An emulator was not launched. The following remain unverified.

- Camera/location denial, approximate location, permanent denial, app restart and orientation/screen insets.
- Held-out outdoor positives and confusing negatives, including GPS conflict, ambiguity and missing reference coverage.
- GPS-only error versus recognized reference vicinity at independently surveyed observation spots.
- Actual tracking latency, drift, heading reliability, texture loss and recovery on a low-end phone.
- Region download, storage failure and saved-area restart in airplane mode.
- Viewer behavior on a second device, revocation, expiry, and foreground sharing pause.
- Recovery after the backend goes offline during a scan and after the user cancels.
- Performance and battery use. No real-world positioning accuracy or reliability has been measured here.
