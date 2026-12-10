# Physical-device acceptance

No phone verification is claimed. Use Android API23 or newer. Install with `adb install -r <APK path in FINAL_RELEASE_REPORT.md>`. This is a debug-signed candidate. Do not uninstall automatically if signatures differ; preserve app data and old APKs.

1. Record phone model, Android version and APK identity. Deny/restore camera and GPS permissions; test background/resume, rotation and full-map return.
2. With backend stopped, obtain a real outdoor GPS fix. Select a safe destination, Start/Pause and rotate. Verify direct bearing is labeled when no local street route exists. Check stale GPS and heading warnings.
3. Start the backend on trusted Wi-Fi using docs/setup/INSTALL.md and an authorized survey. Set its private LAN origin in Menu. Warm models before scanning. Test independent landmark/unrelated views and record actual decisions, algorithms and uncertainty.
4. Test GPS assist, visual-only, fixed 50m radius and Automatic. Landmark vicinity must remain distinct from the navigation marker. Ranking must not be presented as accuracy.
5. Cancel, retry, disconnect/reconnect and retry. Use two clients; a timed-out scan must not satisfy another request.
6. Save a small street area, cancel once, retry. Restart in airplane mode. Test local graph routing and uncached areas. Unsupported offline visual recognition must remain explicit. Delete saved data and verify UI.
7. Track textured/blank scenes and fast movement. Loss must appear. Camera flow has unknown metric scale; steps assume stride. Sensor availability is not calibrated accuracy.
8. Share with consent and a second client. Verify stop, expiry, and pending offline revocation after reconnection.

Record PASS/FAIL/DEFERRED and evidence for each step. Developer fixture responses must remain TEST RESPONSE. Use a safe route and spotter; do not walk in traffic while looking through the camera.
