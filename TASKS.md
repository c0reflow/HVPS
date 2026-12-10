# Sprint queue — requires explicit start
|Owner|Task|Dependency|Acceptance|
|---|---|---|---|
|Antigravity|Visual localization and Node adapter|Surveyed references, separate test images|Held-out match, unrelated photo rejection, invalid input and timeout tests|
|Codex|Camera HUD, GPS, full map and destination|Camera/location permission; licensed tiles|Permission fallback, consistent marker and distance on returning to HUD|
|Codex|Direction and degraded tracking|Position and destination|Rotation updates arrow, unreliable heading flagged; route instructions only with actual route|
|Antigravity|Landmark address|Survey metadata|Known coordinate gives supported label; outside coverage returns unknown|
|Antigravity|Share API and viewer|Position contract|Second client receives latest fix; expired and revoked tokens fail|
|Codex|Sharing UI and offline preload|Share endpoints; offline-permitted tiles|Consent and revoke work; cached area opens offline with attribution and bounded storage|
|Codex|Integration|Reviewed backend commits and phone|Build APK, exercise real workflow and record pass/fail/deferred per feature|
