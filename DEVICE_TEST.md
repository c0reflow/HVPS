The 0.1.2 pre-merge worker gate currently fails. No 0.1.2 APK is available. Preserve the 0.1 and 0.1.1 candidates while Antigravity corrects the timeout/cancellation and stderr failures. Execute this checklist only after the corrected backend passes the independent worker and hybrid-decision suites.

Before physical QA, record the backend commit and test two simultaneous clients. Cancel or time out one recognition request and confirm the other client receives its own result. Restart the worker process and confirm recovery. Any mixed, missing or obsolete result is a failure.
# Physical-device test for the next integrated APK

1. Keep the 131aa7d APK as the fallback. Install HVPS-Prototype1-0.1.1.apk when available.
2. Start the backend with its surveyed dataset and connect phone and computer to the same private LAN. Enter the computer's LAN URL in Menu, Backend address. Use Check backend connection.
3. Allow camera and location. Confirm a real GPS fix and its reported accuracy. Open Localization settings and check the 100 m minimum adaptive radius.
4. Capture a surveyed landmark. Verify progress, actual executed algorithms, server search radius, candidate count, decision and uncertainty. The reference marker must remain separate from the phone's GPS marker.
5. Repeat with an unrelated view, an ambiguous reference and unavailable reference coverage. The b446451 backend has known ambiguity/telemetry regressions recorded in FINAL_REPORT.md; preserve any unexpected result as a failure. Confirm NO_MATCH, UNCERTAIN and INSUFFICIENT_REFERENCE_DATA when the backend returns them.
6. Test GPS_CONFLICT using the backend's controlled test procedure. Confirm the phone's GPS position remains unchanged by the conflicting reference.
7. Cancel a scan while matching, retry it, then interrupt the backend connection. Old responses must not replace the cancelled result. The error should remain retryable.
8. Preload a small street region, select a destination and reopen the saved region in airplane mode. Check local route coverage, compass direction and unavailable-map boundaries.
9. Observe relative tracking with a textured scene, then cover the camera and uncover it. Flow and keyframe recovery have unknown metric scale. Geographic offline relocalization requires a surveyed reference package and its integration.
10. Check sharing on a second device, then revoke the viewer link and pause the app. Confirm expiry and foreground-only updates.

Record phone model, Android version, APK hash, backend commit, dataset version and each observed pass/fail. Measure position error only against independently surveyed observations. Human testing governs accuracy and demonstration acceptance.
