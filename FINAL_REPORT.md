> Historical log. Current verified status is in [FINAL_RELEASE_REPORT.md](FINAL_RELEASE_REPORT.md).

# HVPS 0.1.2 pre-merge review

Review target is Antigravity commit 7ba25ac58d58efe8a112908ed765fb098427d2de. It was tested from an isolated Git archive, outside both active worktrees, using the existing Python environment. It has not been merged because the worker correctness gate failed. Version 0.1.2 has not been built or released.

| Independent check | Actual result |
|---|---|
| Previous hybrid-decisions.mjs regression harness | 6 passed, including all five decision scenarios |
| Concurrent payload correlation and request parameter forwarding | Passed |
| Worker reuse across requests | Passed, same controlled-worker PID |
| Crash recovery | Passed |
| Mismatched/late response ID rejection | Passed |
| Queued request following a predecessor timeout | Failed, HTTP 400 instead of successful result |
| Diagnostic stderr draining | Failed, stderr pipe fills and request reaches HTTP 504 |
| Client cancellation followed by queued request | Failed, queued result receives HTTP 400 |
| Worker safety harness total | 3 passed, 3 failed |
| Isolated dependency resolver configuration | Passed offline tasks check in 34 seconds |

The timeout path kills the old process and immediately starts another. The old process exit callback then clears the shared worker state and rejects the new process's active request. Callbacks need process-generation guards. The worker stderr pipe also needs continuous draining. C-021 and C-022 publish reproductions and the review gate to Antigravity.

Subsequent commit e0cd887 and mailbox A-014 add MixVPR and offline-package metadata, but inspection shows the same failing worker lifecycle code. That commit is also held outside the integration branch. The offline endpoint still needs usable reference/descriptor assets and complete integrity metadata for geographic relocalization.

These tests use controlled worker fixtures and synthetic landmark images. They establish engineering regressions without a physical accuracy claim. Persistent pipeline initialization is present, but successful on-device positioning and real-world model accuracy remain unverified.

DEPENDENCY_RECOVERY.md now contains exact manual PowerShell commands and an isolated dependency-recovery Gradle project. Network elevation is unavailable in the managed permission profile. Existing caches, build-offline.ps1 and both previous APKs remain intact. Actual native artifact downloads remain blocked.

Before release, rerun checks/worker-safety.mjs and checks/hybrid-decisions.mjs against the corrected backend, then the integrated API suite, Android policy checks, build/signature/version/integrity checks and DEVICE_TEST.md. The next Android APK must retain the 45-second recognition read timeout.

The following section records the preserved 0.1.1 candidate.

---
# HVPS Prototype 1 production API integration candidate

Version 0.1.1 integrates backend commit b44645189586efe6389b6aefaa80bf4c44caebfe. This is an engineering candidate for independent phone testing. The project remains in progress.

## Artifacts

| Artifact | Details |
|---|---|
| New APK | ../outputs/HVPS-Prototype1-0.1.1.apk |
| Package | bd.hvps.app, versionCode 2, versionName 0.1.1 |
| Android support | Minimum API 23, target API 35 |
| File size | 998,927 bytes |
| New APK SHA-256 | 7841FCDBF52452EF1F7E564CC7B3A296F4067E9FEF5E2C33921B38C770372702 |
| Preserved fallback | ../outputs/HVPS-Prototype1.apk from 131aa7d |
| Fallback SHA-256 | A4E3B40C2CC5436A4950296CC7524FAF57F419770E1C82B1CC4A233CF5345DA2 |

The isolated offline build passed. Android assembleDebug completed its final packaging stage in 2m 25s. Android apksigner verified v1/v2 signatures. aapt verified versionCode 2, SDK declarations and the launchable MainActivity.

## Android production response handling

| Field | Application behavior |
|---|---|
| decisionState | Supports MATCHED, UNCERTAIN, NO_MATCH, GPS_CONFLICT and INSUFFICIENT_REFERENCE_DATA; unknown states fail conservatively |
| gpsConflict | true overrides accepting a matched reference as positioning evidence |
| searchRadiusM | Displays the server-reported value, separately from the initial radius calculated from current GPS accuracy |
| candidateCount | Displays only the reported count |
| algorithmsExecuted | Displays only supplied executed names; requested or available algorithms are never substituted |
| modelAvailability | Displays server-reported unavailable models, including MixVPR when false |
| latencyMs | Shows reported processing time in visual-result details |
| rejectionReason | Shows the reported rejection detail |
| Landmark coordinates | Shows a separate reference-vicinity marker, without replacing the phone's GPS fix |
| uncertaintyM | Requires finite nonnegative uncertainty before accepting a recognized vicinity; labels it estimated |

GPS-assisted mode defaults to minRadiusM=100 and adaptiveRadius=true. Its initial radius is max(100,2*reported horizontal accuracy). Visual-only requests omit GPS coordinates and accuracy. The backend owns expansion and candidate filtering.

Recognition uses a 45-second socket read timeout plus a 5-second connection timeout, accommodating the published 15-second worker limit and request overhead. Cancellation disconnects the request and ignores obsolete response generations. Retry, HTTP 503/504, malformed response and connection-loss handling remain available.

The existing portrait camera HUD, draggable minimap, full-map destination flow, local OSM walking graph, offline street-region storage, heading marker, landmark address lookup and foreground sharing UI are retained. The current runtime remains on the working platform-camera/OSM fallback implementation.

## Actual verification results

| Verification | Result |
|---|---|
| Versioned Android build and package/signature verification | Passed |
| Compiled Android policy/cancellation regressions | 17 passed |
| Initial b446451 backend-owned suite | 11 passed |
| Latest combined backend and pilot startup run | 10 passed, 2 failed |
| New real HTTP decision/telemetry harness | 2 passed, 4 failed, including parent suite |
| Previous unchanged graph/OSM/relative-flow regressions | 22 passed in the preceding candidate verification |
| Previous unchanged Python positioning reference suite | 7 passed in the preceding candidate verification |

The combined API run's underlying failure was held-out fixture recognition returning HTTP 504 at the production 15-second worker deadline. The parent suite also counts as failed. This recurred after Android packaging, so cold inference remains a measured runtime limitation on this host. Android handles the timeout as retryable.

checks/hybrid-decisions.mjs exercises the real production endpoint using synthetic test images. It uses a 45-second diagnostic worker bound to examine outcome semantics independently of cold-start timeout. It found three b446451 correctness gaps.

- Expanded GPS_CONFLICT searches retain the initial radius/count, instead of the active expanded values.
- Low-keypoint images return a legacy no_match without the compact decision/telemetry fields.
- Two indistinguishable reference identities return MATCHED instead of UNCERTAIN.

These regressions remain open. C-013 and C-015 request corrections from Antigravity. The Android policy handles all five states, but the backend currently cannot produce every required state correctly.

The optional AndroidClientChecks and VisualContractChecks harnesses require a JVM org.json implementation unavailable in the host cache. They were not executed. Android JSON parsing, UI behavior and physical camera/sensor behavior still require device acceptance.

## Follow-up backend worker review

Antigravity published ba786b7 with a persistent worker after b446451. It was reviewed and held out of this integration branch. Its single workerPending record can be overwritten by concurrent requests, a late timed-out result can be assigned to another request, and minRadiusM/adaptiveRadius are not forwarded by worker_server.py. C-018 requests serialization/correlation, timeout recovery, spawn-error handling and complete parameter forwarding. This candidate continues to use b446451's separate worker process path.

MixVPR availability does not block this integration. It remains reported unavailable until a verified checkpoint and loader are provided.

## Dependency recovery

DEPENDENCY_RECOVERY.md records the investigation. DNS lookup and DNS configuration inspection are denied to the available executor. Maven Central and Google Maven name resolution fail there. Repository configuration is appropriate, offline mode is explicitly supplied by verification commands, and required cache artifacts are missing.

No system-wide networking setting was changed. Native CameraX, MapLibre Native and OpenCV Android remain blocked. build-offline.ps1 preserves the fallback build using the installed Gradle Kotlin compiler/runtime and Android packaging tools. The previous verified APK and existing caches were retained.

## Offline positioning

The portable on-device Shi-Tomasi/Lucas-Kanade frontend reports relative pixel flow, keyframe recovery and tracking loss with unknown metric scale. Heading uses device sensors. Hardware step tracking uses an explicitly assumed 0.7 m stride and increasing uncertainty.

Absolute GPS positioning, recognized landmark vicinity and relative tracking remain distinct. Geographic offline relocalization is unavailable until Antigravity supplies a surveyed reference package and an Android integration contract. C-010 and C-014 request that handoff. Camera pose and metric VO displacement are not fabricated.

## Independent physical-device testing

Use DEVICE_TEST.md for the short checklist and README.md for LAN backend startup. Start from this integration worktree to use the reviewed backend version. Record the APK hash, backend commit, dataset version, phone model and Android version.

No physical-device accuracy, field reliability, battery performance or competition readiness is claimed. Phone testing must cover permissions, GPS accuracy, all backend decision states, cancellation/retry, connection recovery, saved-region airplane-mode restart, tracking loss/recovery and sharing on a second device.
