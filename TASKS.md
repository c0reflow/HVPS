# Prototype 1 development queue

## Final integration checkpoint

The owner authorized selective review of Antigravity Android 440b3ac. Current canonical Android path is android/. See IMPLEMENTATION_AUDIT.md and FINAL_ACCEPTANCE_MATRIX.md before relying on historical completion claims. Codex owns the release/final-prototype branch and final integration; other worktrees remain preserved.

Release acceptance requires an independently verified APK, actual model execution, eight worker safety checks, explicit test failures/limitations, and human phone acceptance. Custom offline shapes, complete calibration, AR and geographic offline recognition remain incomplete. No GitHub push or open-source license is authorized.
|Owner|Task|Dependency|Acceptance|
|---|---|---|---|
|Antigravity|Visual localization and Node adapter|Surveyed references, separate test images|Held-out match, unrelated photo rejection, invalid input and timeout tests|
|Codex|Camera HUD, GPS, full map and destination|Camera/location permission; licensed tiles|Permission fallback, consistent marker and distance on returning to HUD|
|Codex|Direction and degraded tracking|Position and destination|Rotation updates arrow, unreliable heading flagged; route instructions only with actual route|
|Antigravity|Landmark address|Survey metadata|Known coordinate gives supported label; outside coverage returns unknown|
|Antigravity|Share API and viewer|Position contract|Second client receives latest fix; expired and revoked tokens fail|
|Codex|Sharing UI and offline preload|Share endpoints; offline-permitted tiles|Consent and revoke work; cached area opens offline with attribution and bounded storage|
|Codex|Integration|Reviewed backend commits and phone|Build APK, exercise real workflow and record pass/fail/deferred per feature|

For every row, apply the mandatory AGENTS.md communication protocol in C:\Users\m0ini\Documents\Codex\2026-12-10\hvps-phase-0-rapid-environment-initialization-3\hvps-shared. Task acceptance includes the mailbox checks, a completion message with tests and commit SHA, and an atomic update of your own status record.

## Resumed Android integration
- Codex owns the hybrid response adapter and GPS settings. Acceptance covers all five decisions, conservative malformed-response handling, a 100 m adaptive radius floor, visual-only GPS omission and cancellation.
- Codex owns the portable camera-flow frontend and sensor bridge. Acceptance covers relative pixel flow, keyframes and loss states without metric VO displacement.
- Antigravity owns the production hybrid endpoint. Compact decisionState, candidateCount and searchRadiusM fields and the learned matcher integration are requested in C-007 and C-008.
- Native CameraX, MapLibre Native, OpenCV pose estimation and surveyed offline relocalization remain dependency gates. Human phone testing governs acceptance.
