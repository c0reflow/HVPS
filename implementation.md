# HVPS — Hybrid Visual Positioning System

**Implementation blueprint v1.0 | 10-day competition MVP | Status: proposed, not executed**

## 1. Mission and scope
Build a pedestrian positioning prototype for narrow Bangladeshi streets where GNSS can be unreliable. Use GPS to shortlist landmarks, camera matching to establish an initial pose, then local visual-inertial tracking and offline routing. Support ordinary Android phones without ARCore. Demonstrate on one surveyed 200–500 m corridor with 15–30 reference landmarks. Do not claim nationwide coverage or guaranteed centimeter accuracy.

**Success targets (not measured results):** median horizontal error ≤5 m at surveyed checkpoints and improvement over GPS-only baseline; initial fix ≤5 s on a usable network; local tracking ≥15 Hz on the test phone; offline route completion without network; explicit degraded-state warning when tracking fails.

## 2. System architecture

```mermaid
flowchart TD
 A[Android camera + GPS + IMU] --> B{Initial fix available?}
 B -->|Online| C[Node.js localization API]
 C --> D[Python OpenCV matching worker]
 D --> E[(Surveyed landmark database)]
 D --> F[Pose + covariance + quality]
 B -->|Offline| G[Downloaded landmark package]
 G --> H[Local feature matching]
 H --> F
 F --> I[On-device visual-inertial tracking]
 A --> I
 I --> J[Confidence and relocalization manager]
 J -->|Low confidence| H
 J --> K[Offline route engine]
 K --> L[Camera arrows + 2D map]
 M[(OSM tiles + route graph)] --> K
```

Android owns continuous tracking; the server receives only selected initialization/relocalization frames with consent, not live video. Node.js orchestrates a Python/OpenCV worker to avoid implementing CV in JavaScript. Offline matching is restricted to downloaded surveyed areas. GPS-only fallback is clearly labeled.

## 3. Agent operating model

| ID | Model / environment | Ownership | Deliverable |
|---|---|---|---|
| A0 | ChatGPT Pro, strongest reasoning model available | docs/contracts, integration decisions | ADRs, contracts, merge approval |
| A1 | Codex coding agent if available | android/app, camera and sensors | timestamped sensor stream and Android shell |
| A2 | Gemini Pro | services/vision, dataset scripts | retrieval, geometric verification, pose estimator |
| A3 | GPT-6.2 High or strongest available reasoning model + coding agent | android/tracking | local VO, scale handling, confidence |
| A4 | Codex | services/api, database | validated localization and package endpoints |
| A5 | Gemini Pro | mapping, package builder | offline tiles, pedestrian graph, routing |
| A6 | Gemini Pro | android/ui | map, overlay, status and onboarding |
| A7 | ChatGPT Pro, independent reasoning session | tests, evaluation | test harness, security review, benchmark report |

Model names are role recommendations, not verified account entitlements. Select the highest available Gemini Pro reasoning model and the strongest ChatGPT reasoning option; use coding agents for repository edits. Subscriptions do not imply API credits, unlimited parallel sessions, or automatic cross-provider coordination. If Gemini cannot edit the repository directly, ask it for patches and apply them in its assigned worktree. No paid AI inference is required at runtime.

```mermaid
flowchart TD
 U[Human project owner] --> A0[Architect / coordinator]
 A0 --> C[Shared contracts v1]
 C --> A1[Android]
 C --> A2[Vision]
 C --> A3[Tracking]
 C --> A4[Backend]
 C --> A5[Mapping]
 C --> A6[UI]
 C --> A7[QA]
 A1 --> I[Integration branch]
 A2 --> I
 A3 --> I
 A4 --> I
 A5 --> I
 A6 --> I
 A7 --> Q{Acceptance gates}
 I --> Q
 Q -->|Pass| R[Demo release]
 Q -->|Fail| A0
```

### Parallel execution rules
1. Human creates repository, initial contracts and separate worktrees. A0 freezes interfaces before implementation; each agent can start with mocks.
2. One writer per directory. Shared Gradle files, manifests, contracts and dependencies are owned by A0; other agents request changes via PR.
3. Each task has ID, owner, inputs, acceptance tests, dependencies and output paths. Agents commit small changes, never merge their own PRs, never modify another worktree.
4. A7 reviews against contracts independently. A0 merges in dependency order after CI passes. Human handles device permissions, field data, real-world tests and credentials.
5. Run 3–6 independent sessions concurrently where account limits allow; otherwise batch by dependency. At each checkpoint collect commit SHA, test output, blockers and next action. Do not assume agents communicate automatically.

## 4. Repository and startup

```text
hvps/
  implementation.md
  AGENTS.md
  docs/{contracts,adr,tasks,status}/
  android/{app,tracking,ui}/
  services/{api,vision}/
  mapping/{builder,router}/
  datasets/{manifests,fixtures}/
  tests/{contract,integration,field}/
  scripts/
```

Run from the new repository root (Git Bash or WSL; keep Android builds on a supported SDK environment):

```bash
git init -b main
mkdir -p docs/{contracts,adr,tasks,status} android/{app,tracking,ui} services/{api,vision} mapping/{builder,router} datasets/{manifests,fixtures} tests/{contract,integration,field} scripts
# Copy implementation.md here and create AGENTS.md using the rules below.
git add implementation.md AGENTS.md
git commit -m 'Initialize HVPS plan and agent rules'
for role in android vision tracking api mapping ui qa; do
  git worktree add -b agent/$role ../hvps-$role main
done
git branch integration
```

Add .gitignore for secrets, raw images, SDK caches and large maps. Use Git LFS or private object storage for approved large datasets. A0 creates Gradle multi-module scaffold and contract fixtures before agents sync. Use JDK/Android Gradle Plugin compatible versions pinned after a smoke build; Node.js LTS, Python virtual environment, OpenCV Android SDK and Python OpenCV, SQLite for MVP metadata. No Google Maps billing dependency.

## 5. Shared interface contracts (freeze on Day 1)

Coordinate convention: WGS84 lat/lon in degrees; local ENU meters relative to a fixed surveyed origin; camera OpenCV axes x right, y down, z forward; pose rotation quaternion xyzw mapping camera to ENU. Use monotonic nanoseconds for local sensor fusion and UTC milliseconds for server logs; never subtract across clocks. All uncertainties use documented units. Calibrate camera intrinsics per resolution and camera ID; transform IMU/body coordinates explicitly.

| Interface | Inputs | Outputs / failure |
|---|---|---|
| POST /v1/localize | multipart JPEG + JSON GPS, accuracy, intrinsics, request ID | pose, covariance, inliers, status; no_match / invalid_input |
| GET /v1/packages/:id/manifest | package ID | version, bounding box, checksums, file sizes, attribution |
| GET /v1/packages/:id/files/:name | validated file name | immutable package asset |
| TrackingEngine.initialize | validated pose + camera calibration | tracking session |
| TrackingEngine.pushFrame / pushImu | timestamped frame / sensor sample | asynchronous PoseEstimate |
| Router.route | ENU or WGS84 start/end, pedestrian graph | polyline, maneuvers, distance or no_route |
| UI state | pose, route, confidence, age | overlay or fallback map |

Example localization response (illustrative fixture, not a real fix):

```json
{"schemaVersion":1,"requestId":"demo-01","status":"ok","origin":{"lat":23.73,"lon":90.42,"altM":0},"positionEnuM":[2.0,3.0,1.5],"rotationXyzw":[0,0,0,1],"positionCovarianceM2":[[4,0,0],[0,4,0],[0,0,9]],"inliers":32,"reprojectionErrorPx":2.1,"source":"visual"}
```

Use OpenAPI + JSON Schema, Kotlin data classes and golden fixtures. Reject stale fixes, malformed images, invalid quaternions and incompatible package versions. A covariance estimate is not a calibrated probability until validated.

## 6. Work packages and implementation details

### A1 — Android foundation
- CameraX ImageAnalysis with KEEP_ONLY_LATEST; close frames promptly; downsample grayscale for CV. SensorManager accelerometer/gyro, optional rotation vector; location via Android location APIs. Record timestamp and calibration metadata; check camera/IMU clock alignment.
- Permissions, lifecycle, background cancellation, offline storage and replay mode. Expose frame and sensor interfaces without importing UI.
- Acceptance: build APK; 60 s capture/replay; no unbounded queue; camera and location denial handled.

### A2 — Landmark localization
- Survey landmarks from multiple viewpoints, record coordinates and reference images; separate test captures by session. GPS accuracy-aware shortlist (e.g. 50–150 m, expand if needed). ORB descriptors + Hamming matching, ratio/mutual checks, RANSAC geometric verification. Compare retrieval speed before adding learned descriptors.
- Metric pose requires known 3D landmark points and calibrated camera: use solvePnPRansac then refine. Build a small surveyed 3D landmark set or a calibrated planar target for the demo. A matched photo alone does not yield exact metric position; if only 2D reference photos exist return coarse landmark vicinity, not fabricated 6DoF.
- Acceptance: held-out positives and confusing negatives; log inliers, reprojection error, latency and false fixes. Initial thresholds (e.g. ≥20 inliers, ≤3 px reprojection error) must be tuned on validation data.

### A3 — Local tracking
- Track features with pyramidal Lucas–Kanade or ORB matching; reject outliers; estimate relative rotation/translation with essential matrix and recoverPose when geometry supports it. Handle pure rotation and low parallax separately.
- Monocular translation has unknown scale. MVP uses surveyed metric anchors and conservative pedestrian step/IMU estimates for scale; gyro for orientation. Do not claim full VIO from a simple filter. Avoid double-integrating raw accelerometer as primary position source. Optional error-state EKF only if observability and tests are adequate.
- Track quality from feature count, residuals, age and uncertainty. Keyframes, local landmark re-fix and GPS correction when trustworthy. On loss freeze last reliable pose, show uncertainty, attempt reinitialization.
- Acceptance: replay stationary, straight, turning, occluded and low-texture cases; report drift per 100 m, tracking frequency and failure recovery.

### A4 — API and data
- Node.js REST service with request validation, image size limits, rate limits, timeout and bounded worker concurrency. Python worker runs separately; return typed failures. SQLite landmark metadata and immutable package files. TLS for deployed demo; local LAN development permitted.
- Strip unnecessary EXIF, minimize retention, avoid logging raw frames and exact user locations by default. Validate package paths and checksums; no credentials in Git.
- Acceptance: contract tests, concurrent requests, malformed image, timeout, worker restart, offline package integrity.

### A5 — Mapping and offline packages
- Extract pilot area OSM data from a permitted source; build MBTiles or compatible vector tiles and a pedestrian graph. Respect OSM attribution and ODbL obligations; do not bulk download public tile servers or Google Maps tiles.
- Route with A* using distance heuristic and pedestrian access tags; support disconnected graph errors. Package tiles, graph, landmark descriptors/3D points, manifest, origin and checksums. Download atomically and verify before activation.
- Acceptance: route with airplane mode enabled, no hidden network calls, correct attribution, corrupt package rejected.

### A6 — UI and guidance
- Camera preview, direction arrow, map, destination picker, download progress and confidence indicator. Compute arrow using route bearing relative to camera heading; use camera projection only when calibrated pose supports it. Screen-space arrows are not world-locked AR; label appropriately.
- Show GPS-only, visual fix, tracking, degraded and offline states. Do not present stale pose as live. Keep user attention on surroundings.
- Acceptance: UI runs against mock pose and route; no false precision; fallback map when heading unreliable.

### A7 — QA and evaluation
- Contract fixtures, unit tests for ENU conversion, quaternion transforms, routing, confidence, API validation and package integrity. Integration tests using replay data. CI: Android build/test, Node tests, Python tests, schema compatibility; real device testing remains manual.
- Independent review for coordinate errors, time alignment, scale ambiguity, dataset leakage, privacy and performance. Record failures rather than hide them.

## 7. Ten-day execution schedule

```mermaid
gantt
 title HVPS parallel delivery (relative days)
 dateFormat YYYY-MM-DD
 axisFormat %d
 section Foundation
 Contracts and scaffold :crit, a0, 2026-12-10, 1d
 section Parallel agents
 Android capture :a1, 2026-12-11, 3d
 Survey and localization :crit, a2, 2026-12-11, 4d
 Tracking and replay :a3, 2026-12-11, 4d
 Backend API :a4, 2026-12-11, 3d
 Offline maps :a5, 2026-12-11, 3d
 UI with mocks :a6, 2026-12-11, 4d
 QA fixtures and review :a7, 2026-12-11, 5d
 section Integration
 Online fix and tracking :crit, i1, 2026-12-15, 2d
 Offline end-to-end :crit, i2, 2026-12-17, 1d
 Field benchmarks :crit, i3, 2026-12-18, 1d
 Demo freeze :crit, i4, 2026-12-19, 1d
```

Dates assume a Dec 10 start; shift as needed. Human survey begins Day 2. Day 1 gate: contracts and mock build. Day 4: API, maps and capture smoke tests. Day 5: metric anchor proof or scope reduction. Day 7: integrated online path. Day 8: offline path. Day 9: field tests. Day 10: release freeze, demo recording and poster. If metric VO is not stable by Day 7, ship landmark re-fixes + clearly labeled step/heading tracking rather than claiming full VIO.

## 8. Runtime state machine

```mermaid
stateDiagram-v2
 [*] --> Uninitialized
 Uninitialized --> Localizing
 Localizing --> Tracking: verified metric fix
 Localizing --> GPSOnly: no reliable match
 Tracking --> Degraded: uncertainty rises
 Degraded --> Relocalizing
 Relocalizing --> Tracking: verified fix
 Relocalizing --> GPSOnly: timeout
 GPSOnly --> Localizing: retry or new landmark
```

## 9. Evaluation and graphs

Use ≥3 routes or repeated directions on the pilot corridor, ≥10 runs total if feasible, with surveyed checkpoints independent of reference-image capture. Compare paired GPS-only, GPS+visual fix and full hybrid runs. Record horizontal error at each checkpoint, median/P90 error, fix success rate, false-fix rate, time-to-fix, drift, tracking rate, battery and offline completion. Report sample counts, phone model, conditions and uncertainty of ground truth. Survey tape/known control points or reliable surveyed coordinates; phone GPS is not ground truth. Report local relative error separately if absolute survey accuracy is insufficient.

```mermaid
xychart-beta
 title "Illustrative acceptance targets — NOT measured"
 x-axis [InitialFixSeconds, MedianErrorMeters, TrackingHz]
 y-axis "Numeric target (mixed units)" 0 --> 20
 bar [5,5,15]
```

The chart above summarizes targets in different units; it is not a comparative performance chart. Use separate real-data charts for final results: paired GPS vs HVPS error in meters, CDF of error, drift versus distance and latency distribution.

| Metric | GPS baseline | HVPS measured | Target |
|---|---|---|---|
| Median checkpoint error | TBD | TBD | ≤5 m and better than baseline |
| P90 error | TBD | TBD | report, improve over baseline |
| Initial fix latency | TBD | TBD | ≤5 s median |
| Tracking frequency | N/A | TBD | ≥15 Hz |
| Offline completion | TBD | TBD | ≥9/10 runs |
| False visual fixes | N/A | TBD | ≤1/20 negative trials (pilot target) |

CSV schema: run_id,mode,checkpoint_id,truth_e,truth_n,estimate_e,estimate_n,error_m,fix_ms,tracking_hz,quality,offline,device,notes. Generate plots from actual CSV with Python matplotlib; no invented benchmark data.

## 10. Risks and scope control

| Risk | Mitigation / decision |
|---|---|
| Monocular scale drift | metric anchors, step estimates, frequent re-fix; label degraded |
| Repetitive buildings / night | geometric checks, negative tests, abstain |
| Poor survey accuracy | local control points; disclose absolute uncertainty |
| Device thermal load | downsample, bounded queues, benchmark on target phone |
| Agent merge conflicts | worktrees, ownership, frozen contracts, independent review |
| Account or quota limits | batch tasks; no assumption of API access |
| No network or missing package | preflight download; GPS/map fallback when available |
| Schedule slip | prioritize one corridor and reliable demo; drop learned models and world-locked AR |

## 11. Copy-ready agent launch instructions

Paste the following common prompt into every agent session, then append the role-specific assignment below. Give each agent this file, AGENTS.md, the contracts and its own worktree path.

> You are HVPS agent {ID}. Read implementation.md and docs/contracts before editing. Work only in your assigned paths and branch. Implement the smallest testable MVP; use mocks for unfinished dependencies. Do not invent benchmark results or silently change shared interfaces. Request contract changes through A0. Run relevant tests, commit changes, and return commit SHA, files changed, commands/results, blockers and next action. Do not merge or access credentials. If you lack repository access, produce a unified patch and test instructions instead.

| Agent | Append to common prompt |
|---|---|
| A0 | Create ADRs, OpenAPI/schema, Gradle scaffold, fixtures, task files and CI. Approve integration order. Do not implement every module yourself. |
| A1 | Implement CameraX and timestamped sensor interfaces with replay support; own android/app. |
| A2 | Implement surveyed landmark dataset format, ORB retrieval and geometric verification; metric PnP only with known 3D points; own services/vision. |
| A3 | Implement tracking state machine, VO, conservative scale estimation and uncertainty; own android/tracking. |
| A4 | Implement Node API and Python worker adapter with typed failures and package endpoints; own services/api. |
| A5 | Build offline OSM package and pedestrian A* routing; own mapping. |
| A6 | Build navigation UI against mock contracts, heading overlay and degraded states; own android/ui. |
| A7 | Build independent tests and benchmark harness, review PRs and publish evidence; own tests. |

### Status handoff template

```text
Task: HVPS-___ | Agent: ___ | Branch: ___
Commit: ___ | State: ready / blocked / review
Contracts version: ___
Changed files: ___
Tests run and actual results: ___
Known limitations: ___
Dependency requests: ___
Next action: ___
```

## 12. Release checklist
- [ ] Contracts frozen and all worktrees initialized
- [ ] APK builds on target non-AR phone
- [ ] Surveyed metric anchor and held-out validation data available
- [ ] Online initialization and local tracking demonstrated
- [ ] Offline package and route tested in airplane mode
- [ ] Degraded tracking and false-match rejection demonstrated
- [ ] Actual benchmark CSV, charts and limitations published
- [ ] Privacy, OSM attribution and dependency licenses reviewed
- [ ] Demo APK, reproducible setup, backup recording and presentation ready

**Definition of done:** a reproducible pilot prototype, measured comparison with GPS, documented failure modes and honest demo. Production-grade citywide localization, crowdsourced mapping, full VIO and universal device support are future work.
