# HVPS 0.2.1 integration candidate

Status: buildable demonstration candidate; independent phone acceptance and public-release approval pending. No positioning accuracy or competition readiness is claimed.

## Repository and recovery

- Canonical repository: `C:\Users\m0ini\Documents\Codex\2026-12-10\hvps-phase-0-rapid-environment-initialization-3\hvps-codex`
- Branch: `release/final-prototype`
- Implementation/lineage commit at report generation: `54b430ee3092953285225ab871b5f12cd04e691a`. The report/CI documentation commit follows it; use `git rev-parse HEAD` for the final documentation-inclusive revision.
- Recovery checkpoint: `757648c`, `recovery/pre-final-integration`.
- Original worktrees, datasets and older APKs remain preserved. Generated APKs and private survey/model assets are ignored.
- Final source structure: android/, backend/api/, backend/vision/, backend/positioning/, checks/, datasets/, models/, benchmarks/, docs/, scripts/, .github/.
- Backend modules were kept together to preserve imports and runtime model paths. Android was moved with Git history and rebuilt.

## Integration decisions

Adopted reviewed Android/API adapters, search/debug controls, multi-reference ranking and weak visual suggestions from Antigravity snapshot 440b3acef60b53dd96eb9fdbe7b358d3048bd062. Codex GPS guidance, archive integrity, sharing revocation and cancellation remain preserved.

Corrected empty-data active_radius access, strict manual candidate boundary, unintended manual-radius expansion, misleading percentage/current-location claims, per-worker availability telemetry and startup/execution timeout coupling. Removed the public OSRM fallback whose pedestrian profile was unverified and single-sample calibration success claims. Disabled implicit XFeat runtime downloads and routine raw API response logs.

Antigravity lineage is recorded separately from selective source adoption; the audit explains rejected behaviors. See IMPLEMENTATION_AUDIT.md and FINAL_ACCEPTANCE_MATRIX.md. No blind workspace replacement or destructive history rewrite was performed.

## Actual verification

| Check | Result |
|---|---|
| Android fallback build after relocation | BUILD SUCCESSFUL; 35 tasks, 3m7s |
| Final light-theme build | BUILD SUCCESSFUL; 35 tasks, 1m23s |
| Worker safety incl. slow and bounded startup | 8 passed, 0 failed |
| Empty-data/fixed-boundary Python regression | 3 passed, 0 failed |
| GPS navigation/archive/walking graph/OSM/relative flow host checks | 42 passed |
| Localization policy and cancellation | 17 passed |
| Final API/decision/fixture combined suite | {"tests": ["25"], "pass": ["25"], "fail": ["0"], "cancelled": ["0"]} |
| Actual production regional request | MATCHED; SIFT, RANSAC/spatial geometry, XFeat; 3450ms |
| Actual production global retrieval | UNCERTAIN; MixVPR executed; 1207ms |
| Offline recognition metadata response | supported:false, metadata_only handled |
| APK signature, manifest and ZIP entry readback | Passed; debug v1/v2 signing |
| Physical device / installation / camera screenshots | Not performed; no device connected |

Synthetic checks are engineering regressions. They do not establish independent landmark accuracy. Prior combined model-heavy runs exceeded cold-process deadlines while compiling Android; one isolated worker run exposed real startup timing behavior. Those failures led to separate startup readiness handling and production-path tests. Nonpersistent cold-model execution remains a slower legacy path; production uses persistent workers. The final rerun does not erase earlier failures.

CI workflow is prepared but has not run on GitHub. Full Android JSONObject runtime parsing harness was not run on the host because a real JVM org.json dependency is absent; source compilation, policy checks and API fixtures do not substitute for physical UI tests.

## APK and installation

- APK: `C:\Users\m0ini\Documents\Codex\2026-12-10\hvps-phase-0-rapid-environment-initialization-3\outputs\HVPS-Prototype-0.2.1.apk`
- Package: bd.hvps.app; versionName 0.2.1; versionCode 8 (supplied 0.2.0 was code7); minimum API23, target35.
- SHA-256: `117f50ed46f71799ef11822b1a0955c0d431007ede8dc7dfff4311a1bc0c0f9f`
- Debug certificate SHA-256: 2c40b470ffc069a97bd019b83e2e7ed6ca0a26aa04d6057e83fb85dd7d444050.
- Previous 0.1.x, supplied Antigravity 0.2.0 and intermediate 0.2.1 APKs remain untouched/preserved. This is not a production signing identity.

```powershell
adb install -r "C:\Users\m0ini\Documents\Codex\2026-12-10\hvps-phase-0-rapid-environment-initialization-3\outputs\HVPS-Prototype-0.2.1.apk"
```

Do not uninstall automatically if signatures differ. Use DEVICE_TEST.md for independent acceptance and record PASS/FAIL/DEFERRED.

## Backend startup

From `C:\Users\m0ini\Documents\Codex\2026-12-10\hvps-phase-0-rapid-environment-initialization-3\hvps-codex`, after installing reviewed models and an authorized survey:

```powershell
./start-prototype.ps1 -LanAddress 192.168.1.20 -DatasetDir 'D:/my-authorized-survey'
```

Substitute the computer's actual private IPv4 and survey path. Set that origin in the phone's Backend address setting. Node22+, Python packages in backend/requirements.txt, JDK17 and SDK35/build-tools36 are required. See docs/setup/INSTALL.md and models/README.md. No private survey or model checkpoints are bundled. Wait for `/health` workerReady=true before scanning. Worker execution timeout is 15s; bounded startup is 60s. Android retains 45s read timeout, cancellation and retry; cold startup or a crowded queue can require retry.

## Demonstration and limitations

Suitable for a supervised demo after phone acceptance: real GPS navigation, camera recognition against authorized references, explicit uncertainty/estimated suggestions, actual algorithm telemetry, relative-flow loss and saved-street navigation.

Do not demonstrate as completed: precise camera pose, measured real-world accuracy, full AR/VIO/EKF, geographic offline recognition, nationwide maps, true 3D buildings, ellipse/freehand saved regions, manual waypoint editing, alternate pedestrian routes or validated hardware calibration. Sensor diagnostics are availability/freshness checks. Camera flow has unknown scale; steps assume stride.

Native CameraX/MapLibre/OpenCV Android dependencies remain unavailable under restricted networking. The verified fallback is retained; exact manual recovery is in DEPENDENCY_RECOVERY.md. Actual phone UI/permissions/lifecycle, downloaded-region restart, two-device sharing and held-out field recognition remain human acceptance tasks. Model/image licensing and historical local paths block public publication until owner review.

## GitHub preparation

Proposed repository: c0reflow/HVPS. Pattern scan of all reachable history found no private-key blocks, GitHub token shapes or AWS key shapes, but did find historical absolute local paths. This is not a guarantee of no secrets; see docs/testing/HISTORY_REVIEW.json. Private survey/vendor assets, APKs, caches and logs are excluded from new commits. Original code has no newly assigned open-source license. MixVPR license evidence is incomplete in the local vendor copy; do not redistribute checkpoints without rights review.

No push/public deployment occurred. After owner resolves disclosure/licensing review and explicitly approves publication, these commands create a private repository and push the reviewed branch:

```powershell
git status --short
gh repo create c0reflow/HVPS --private --source . --remote origin
git push -u origin release/final-prototype
```

If origin already exists, inspect `git remote -v` rather than replacing it. Public visibility and release publishing require separate explicit approval. Source history has not been rewritten.
