# Final integration audit

Recovery checkpoint: `757648c`, branch `recovery/pre-final-integration`.
Reviewed Antigravity snapshot: `440b3acef60b53dd96eb9fdbe7b358d3048bd062`.
Supplied APK: version 0.2.0, source versionCode 7. APK manifest/signature require independent verification.

This is a source audit, not physical-device acceptance. Existing APKs and datasets remain preserved.

| Area | Classification | Evidence / integration disposition |
|---|---|---|
| Persistent worker isolation | VERIFIED at previously approved f6bcb54 | Rerun against newer snapshot before adoption. |
| New hybrid ranking / weak suggestions | IMPLEMENTED_BUT_UNVERIFIED | Source has visual evidence thresholds. No measured accuracy claim justified. |
| Empty reference database | BROKEN in newer snapshot | matcher.py references active_radius before assignment on empty-data return. Must fix before integration. |
| Explicit search radius | PARTIALLY_IMPLEMENTED | Android forwards manual radius; backend still expands to 250/500m even when adaptiveRadius=false. |
| Recognition HUD | PARTIALLY_IMPLEMENTED | Shows ranking as percentage and calls landmark suggestion current location. Replace with score and separate vicinity label. |
| Walking route fallback | BROKEN semantics | Public OSRM endpoint with /foot path does not prove pedestrian routing profile. Reject this fallback; preserve actual local pedestrian graph. |
| Gyroscope calibration | PARTIALLY_IMPLEMENTED | One sample stored as bias and described as calibration. Replace with honest diagnostics or validated stationary sampling. |
| GPS / camera / permissions / retry | IMPLEMENTED_BUT_UNVERIFIED on phone | Existing native fallback source and cancellation paths. |
| Relative optical flow / steps | IMPLEMENTED_BUT_UNVERIFIED on phone | Scale unknown; step stride assumed. No precise camera pose. |
| Offline streets and archive verification | VERIFIED by prior host regression tests | Raw OSM graph archive; does not include offline raster imagery or geographic visual recognition. |
| Ellipse / freehand saved areas | NOT_IMPLEMENTED | Existing bounded rectangle/radius selection only. |
| Map rotation / 3D / manual waypoints | PARTIALLY_IMPLEMENTED | Must inspect individual controls before acceptance. No 3D building evidence. |
| Debug console | IMPLEMENTED_BUT_UNVERIFIED | Raw HTTP response logging requires privacy review. |
| MixVPR / XFeat | VERIFIED at prior approved snapshot | Existing actual CPU inference evidence; newer worker environment still requires retest. |
| Held-out field recognition | NOT_IMPLEMENTED as acceptance evidence | Synthetic regressions and screen tests cannot establish geographic accuracy. |
| GitHub preparation | PARTIALLY_IMPLEMENTED | Local-path documents, private datasets, model licenses and history require publication review. No push authorized. |

Integration policy: preserve Codex navigation/archive/sharing improvements; selectively adopt newer search/debug/recognition adapters only after correcting these findings. Do not copy private survey images or model binaries into source history. Keep current build paths until a replacement build passes. The latest instruction changes visual direction to light surfaces with black controls and blue accents; older charcoal UI specification is superseded for final polish.
