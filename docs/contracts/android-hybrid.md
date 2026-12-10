# Android integration contract, Prototype 1

The v1 localization endpoint remains POST /v1/localize. Android accepts both legacy responses and the five hybrid decision states. Backend production wiring is owned by Antigravity. Commit b446451 now provides compact production telemetry. Read backend/INTEGRATION_GUIDE.md and FINAL_HVPS_ARCHITECTURE.md alongside this document.

## Requests

Multipart JPEG is compressed to at most 2,000,000 bytes. Each capture uses a unique requestId. GPS assistance defaults to enabled, gpsFilter=true, minRadiusM=100 and adaptiveRadius=true. Only GPS fixes up to 30 seconds old are sent, with reported horizontal accuracy when available. Visual-only requests send gpsFilter=false and omit lat, lon and accuracyM.

The initial search radius displayed on Android is max(100, 2 * reported accuracy). Backend filtering and expansion own the actual evaluated candidate set. The phone does not invent a successful search or candidate count.

## Responses

Legacy status=ok plus source=visual_vicinity, landmarkId, valid WGS84 coordinates and nonnegative finite uncertaintyM can represent a recognized reference vicinity. Missing or malformed required fields downgrade the result to UNCERTAIN.

| decisionState | Android behavior |
|---|---|
| MATCHED | Show reference vicinity and its uncertainty separately from the GPS fix |
| UNCERTAIN | Show ambiguity and offer another capture |
| NO_MATCH | Preserve positioning state and allow retry |
| GPS_CONFLICT | Preserve GPS positioning and flag the conflict |
| INSUFFICIENT_REFERENCE_DATA | Show reference coverage unavailable and allow retry |

Unknown decision states fail conservatively. Optional candidateCount and searchRadiusM are shown only when supplied. The adapter also accepts legacy diagnostics.calculatedRadiusM and diagnostics.decisionState. A local sanity check flags a legacy matched reference outside the initial GPS radius plus the returned uncertainty as a conflict.

Production top-level telemetry includes gpsConflict, algorithmsExecuted (string array), modelAvailability, latencyMs and rejectionReason. Android displays executed names only from algorithmsExecuted, model absence separately, and server latency/rejection details. gpsConflict=true always suppresses accepting a matched reference as position evidence.

Reference coordinates are not precise camera coordinates. Android does not replace the GPS fix with landmark coordinates. On a phone without GPS the recognized landmark marker can be shown, while geographic camera positioning remains unavailable.

## Cancellation and failure

The phone disconnects cancelled requests and ignores responses from obsolete scan generations, paused activities and older captures. Server work may finish within its own bounded deadline after a client disconnect. HTTP 503, HTTP 504, malformed responses and network failure remain visible and retryable. Android permits a 45-second socket read timeout for recognition plus a 5-second connection timeout, covering the backend's 15-second worker cap and processing overhead. This is a per-operation transport bound, rather than a whole-request stopwatch.

## Production verification gaps

The real endpoint regression in checks/hybrid-decisions.mjs currently reproduces three b446451 issues. Expanded searches retain initial radius/count telemetry, low-keypoint images omit compact outcome fields, and indistinguishable landmark IDs return MATCHED instead of UNCERTAIN. C-013/C-015 request backend corrections. Android still handles all five states conservatively. These failures must remain visible in release reporting until retested against a corrected backend.

## Offline camera and sensor bridge

Android uses its existing platform camera, a bounded single-frame tracking executor, and reduced grayscale frames. The portable frontend implements Shi-Tomasi and pyramidal Lucas-Kanade with forward-backward rejection, keyframe recovery and explicit loss states. It reports relative pixel flow and has no metric scale, camera translation or geographic relocalization output.

Rotation-vector and gyroscope measurements provide heading. A hardware step detector may extend a recent GPS estimate using an explicitly assumed 0.7 m stride and increasing uncertainty. Optical flow never supplies a distance in metres. Native OpenCV Essential Matrix processing, surveyed offline visual relocalization, calibrated scale and field validation remain pending.

## Dependency fallback

Native CameraX, MapLibre Native and OpenCV artifacts are unavailable in the current host cache and Maven DNS is unavailable. Existing camera and OSM street rendering remain operational implementation paths. MapLibre GL JS is available as an optional online WebView renderer, with a labelled tilted flat map. Offline regions contain raw licensed OSM streets and a walking graph. The public OSM tile service is used only for visible online tiles.
