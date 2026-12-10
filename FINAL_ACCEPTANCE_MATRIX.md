# Acceptance matrix

Host verification does not imply physical-device acceptance.

| Feature | Classification | Evidence / remaining work |
|---|---|---|
| Worker correlation, timeout/crash recovery, stale-output rejection, stderr, cancellation isolation | VERIFIED | Eight safety checks passed after readiness fix, including startup deadline regressions. |
| Five localization decisions | VERIFIED on synthetic HTTP fixtures | All five passed in integrated review; final rerun recorded in report. |
| Empty cache / manual geographic boundary | VERIFIED | Three Python regressions passed. |
| MixVPR / XFeat production execution | VERIFIED at prior approved runtime | Current final-runtime verification recorded in report. |
| GPS-only routing and archive integrity | VERIFIED host logic | Phone route and network download need acceptance. |
| Camera / permissions / GPS / heading | IMPLEMENTED_BUT_UNVERIFIED on device | Build alone is insufficient. |
| HUD / minimap / full map / destination / online search | IMPLEMENTED_BUT_UNVERIFIED on device | No real screenshots or touch acceptance. |
| Recognition status / retry / cancellation / uncertainty | IMPLEMENTED_BUT_UNVERIFIED on device | API fixtures are not Android UI tests. |
| Relative flow and step/IMU bridge | IMPLEMENTED_BUT_UNVERIFIED on device | Visual scale unknown; stride assumed. |
| Sharing | VERIFIED earlier host lifecycle; phone unverified | Consent, expiry and revoke need two-client device test. |
| Offline streets / digest / restart | VERIFIED host archive logic | Human airplane-mode test pending. |
| Ellipse/freehand regions | NOT_IMPLEMENTED | Rectangle/radius selection only. |
| Geographic offline visual recognition | NOT_IMPLEMENTED | metadata_only handled as unsupported. |
| Rotation / 3D buildings / alternative pedestrian routes / manual waypoints | NOT_IMPLEMENTED as accepted features | Unverified routing fallback removed. |
| Full gyro/accelerometer calibration and fusion consistency | PARTIALLY_IMPLEMENTED | Availability and freshness diagnostics only. |
| CameraX / MapLibre / OpenCV native AARs | NOT_IMPLEMENTED in fallback | Restricted dependency access; working fallback retained. |
| Field accuracy / competition readiness | NOT_VERIFIED | Independent human acceptance required. |
| Public release | BLOCKED pending review | Licensing, history disclosures and owner approval. |
