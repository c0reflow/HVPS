# HVPS — 24-hour prototype sprint

**Status:** active goal / proposed execution plan  
**Deadline:** T+24 hours from sprint kickoff (record kickoff in UTC+6).  
**Priority:** this file overrides the scope and schedule of `implementation.md` for this sprint only. Preserve the long-term roadmap.

## 1. Current goal

Produce an installable Android APK demonstrating the HVPS vision on one real phone and a small, safe walking route. Do not build a production system. A user opens the camera, obtains an approximate GPS fix, recognizes a surveyed landmark, sees a visual location correction, then follows a direction arrow while moving without continuous server calls.

**Definition of done:** a repeatable live demo, APK, source, setup instructions and honest measured results. A simulated demo is a fallback, not a substitute for a working live prototype.

## 2. Scope lock

| Build now | Defer until after sprint |
|---|---|
| Kotlin, CameraX, Android location and rotation vector | Full VIO, SLAM, EKF, 3D reconstruction |
| Node.js local API + Python OpenCV ORB matching | AI training, cloud infrastructure, accounts |
| 3–5 landmarks with surveyed reference positions | City-wide landmark database |
| Step-based dead reckoning + heading | Metric monocular visual odometry (stretch only) |
| One manually defined waypoint route, camera arrow | OSM tile downloads, routing engine, polished map |
| Offline continuation after initial fix | Full offline visual initialization |

Use existing compatible code where available; do not recreate a working scaffold. No paid inference APIs, Google Maps billing, database server, or new framework unless essential. A landmark match anchors the user to a **coarse reference vicinity**, not an exact camera pose. Use marked observation spots and record their uncertainty. Step tracking is not visual odometry; label it accordingly.

```mermaid
flowchart LR
 A[GPS + camera] --> B[LAN localization API]
 B --> C[ORB + RANSAC]
 C --> D{Verified match?}
 D -->|Yes| E[Coarse visual anchor]
 D -->|No| F[GPS-only / retry]
 E --> G[Local steps + heading]
 G --> H[Waypoint bearing + camera arrow]
 G --> I[Tracking quality / re-anchor]
```

## 3. First 90 minutes — critical path

1. Human: confirm Android phone, USB debugging, JDK/SDK, Python, Node, Git, local network. Pick a 20–50 m route with 3–5 distinctive landmarks and safe observation spots. Collect reference photos and separate test photos; record coordinates and approximate uncertainty. Avoid faces and private imagery.
2. Codex lead: inspect repo, build existing Android app or scaffold a minimal CameraX app; install a smoke APK. Freeze contracts below. Create branch/worktrees and `docs/status/`.
3. Antigravity: independently validate OpenCV installation and ORB matching on sample photos. No Android edits. Prepare reference manifest and positive/negative test fixtures.
4. Once the camera APK and matcher smoke tests work, start parallel implementation. If either fails, simplify immediately rather than spend hours on architecture.

## 4. Agent ownership and parallel work

| ID | Environment / model | Exclusive ownership | Deliverable |
|---|---|---|---|
| C0 | Codex, default capable coding model; higher reasoning only for blockers | root build files, contracts, integration | Buildable scaffold, merges, APK |
| C1 | Codex, normal reasoning | `android/app` | CameraX, GPS, permissions, API client, screen |
| G1 | Antigravity, Gemini Pro available in model picker | `services/vision`, `datasets/manifests` | ORB matcher, RANSAC verification, fixtures |
| G2 | Antigravity, fast coding model if available | `services/api` | Node endpoint, Python invocation, validation |
| C2 | Codex, normal reasoning | `android/tracking`, `android/ui` | Steps, heading, waypoint arrow, quality state |
| H | Human | physical device, survey, final acceptance | Real measurements and demo recording |

Use at most 3–4 simultaneous coding sessions initially: C1, G1, G2, C2 if available. C0 is the coordinator, not another writer of their modules. If session limits prevent concurrency, combine G1/G2 sequentially and keep Android work parallel. ChatGPT Pro or Gemini Pro reasoning chat is an escalation resource only, not a mandatory extra agent. Exact model choices and concurrency depend on available account/tool options; subscriptions do not guarantee unlimited tokens or API access.

```mermaid
flowchart TD
 H[Human owner] --> C0[Codex lead: freeze contract]
 C0 --> C1[Codex Android]
 C0 --> G1[Antigravity vision]
 C0 --> G2[Antigravity API]
 C0 --> C2[Codex tracking + UI]
 G1 --> G2
 C1 --> M[Codex lead: integrate]
 G2 --> M
 C2 --> M
 M --> H2[Human device test]
```

### Git coordination

Reuse existing branches/worktrees if present. Otherwise, after committing scaffold/contracts, run from Git Bash or WSL:

```bash
git worktree add -b sprint/android ../hvps-sprint-android HEAD
git worktree add -b sprint/vision ../hvps-sprint-vision HEAD
git worktree add -b sprint/api ../hvps-sprint-api HEAD
git worktree add -b sprint/tracking ../hvps-sprint-tracking HEAD
```

Open each worktree in its assigned tool. Never let two agents edit the same checkout. C0 alone edits shared Gradle/manifest/dependency files and merges reviewed commits. Request shared changes through status notes. Agents start with fixtures; no waiting for live API. Human/C0 transfers commit SHAs and blockers between tools; they do not automatically communicate. Merge vision, API, tracking/UI, Android integration in dependency order, running smoke tests after each. Never overwrite uncommitted user work.

## 5. Frozen minimal contracts

Reuse compatible existing interfaces; if absent, freeze the following sprint subset in `docs/contracts/prototype.md` before coding. WGS84 degrees; heading clockwise from true north; distances in meters. Convert magnetic heading using declination where available; otherwise label approximate heading.

- `POST /v1/localize`: multipart `image` JPEG (max 2 MB), `lat`, `lon`, `accuracyM` optional GPS fields, `requestId`. GPS shortlists candidates; allow all 3–5 if GPS unavailable. Node calls Python worker with a bounded timeout (5 s), no shell interpolation. Bind to LAN only for testing; do not expose publicly. Delete temporary frames.
- Response example (fixture only):

```json
{"requestId":"demo-1","status":"ok","source":"visual_vicinity","landmarkId":"L01","lat":23.73,"lon":90.42,"uncertaintyM":10,"inliers":28}
```

- Failures: `no_match`, `invalid_input`, `timeout`; no fabricated position. Uncertainty must reflect survey quality and viewing distance; inlier count is not a probability. Use explicit source `gps`, `visual_vicinity`, or `dead_reckoning` in UI.
- Manifest: `id`, `lat`, `lon`, `uncertaintyM`, `referenceImages[]`; paths relative to dataset root. Keep reference and test images separate.
- Tracking: `initialize(lat,lon,uncertaintyM)`, `onStep(headingDeg,stepLengthM)`, `estimate()` returning lat/lon, uncertainty, source, timestamp. Use step detector if available, otherwise tested accelerometer step detection; if neither works show heading-only degraded mode. Default step length 0.7 m is an assumption; calibrate over measured distance. Grow uncertainty as steps accumulate.
- UI: camera preview, source label, GPS and anchor coordinates, match status, heading, next waypoint distance and arrow. Arrow angle = normalized(target bearing − device heading); this is a screen-space compass overlay, not world-locked AR. Freeze/flag arrow if heading unreliable. Use a local JSON waypoint list; manual next waypoint button is acceptable.

## 6. Time budget

```mermaid
gantt
 title 24-hour sprint (relative hours)
 dateFormat HH:mm
 axisFormat %H:%M
 section Foundation
 Setup and contracts :a, 00:00, 90m
 section Parallel
 Android :b, 01:30, 7h
 Vision :c, 01:30, 6h
 API :d, 01:30, 5h
 Tracking and overlay :e, 01:30, 7h
 section Integration
 Merge and live smoke :f, 08:30, 4h
 Field tests and fixes :g, 12:30, 5h
 Repeat demo and package :h, 17:30, 3h
 Buffer and final release :i, 20:30, 210m
```

| Checkpoint | Required evidence / decision |
|---|---|
| T+1.5h | APK smoke, matcher smoke, contracts frozen |
| T+6h | Camera/GPS visible, matcher positive + negative, API fixture, arrow fixture |
| T+8.5h | All core modules committed; stop adding features |
| T+12.5h | Real photo → server → visual anchor → local arrow on phone |
| T+17.5h | Field results, offline continuation, failure states; fix only blockers |
| T+20.5h | Repeatable demo, release candidate, README |
| T+24h | APK, commits, evidence, limitations; hard stop |

## 7. Token conservation — mandatory

- Each agent reads this file, its assigned contract and relevant source files only. Do not ingest the full `implementation.md` unless a specific conflict requires it. Do not repeatedly scan the entire repo or paste complete logs.
- One focused task per session; reuse session context while useful. New session only with compact handoff. Use default/fast models for routine code; high reasoning for geometry, integration failures or critical review.
- Planning response ≤150 words; status ≤100 words; handoff ≤200 words. Ask for code edits, not full code dumps in chat. Read only relevant line ranges; cap log excerpts at ~60 lines. These are output/context discipline targets, not guaranteed billing-token caps.
- Aim for ≤8k input and ≤2k visible output tokens per task iteration where practical. Hidden reasoning, tool output and automatic context may exceed this; check actual tool usage where exposed. Avoid repeated retries: after two failed attempts, send blocker to C0.
- No speculative refactors, duplicate documentation, exhaustive research, UI polish or unnecessary dependencies. Run targeted tests first, full build at merge checkpoints. Keep one concise status file per agent.

### Copy-ready agent prompt

```text
Read PROTOTYPE.md and docs/contracts/prototype.md only, then inspect relevant files.
You are [AGENT ID]. Own only [PATHS]. Implement [DELIVERABLE] against the frozen contract.
Reuse existing code; no unrelated changes, dependencies or full-repo scans.
Work in your assigned worktree. Run targeted tests and commit.
Report in <=100 words: SHA, changed paths, tests, blocker, next action.
After two failed attempts stop and escalate. Do not merge.
```

### C0 kickoff prompt

```text
Read PROTOTYPE.md. You are C0. Inspect existing repo and preserve user changes.
Within 90 minutes establish a buildable scaffold, freeze the minimal contract,
prepare fixtures and separate worktrees, and issue four compact agent tasks.
Do not implement all modules yourself. Keep status concise. Integrate at T+8.5h.
```

## 8. Validation and demo

Run at least 10 held-out positive images and 10 negative/confusing images. Start ORB matching with ratio filtering and RANSAC homography; tune thresholds on separate validation images (e.g. 15–20 inliers as a starting point). Reject ambiguous candidates and low-quality geometry. Record actual match counts and latency; do not tune on final test set. Compare GPS-only and visual-anchor errors at known observation spots, with survey uncertainty disclosed. If the visual fix is worse, report it.

| Metric | Proposed sprint target | Actual |
|---|---|---|
| Positive recognition | ≥8/10 | Not measured |
| Negative false accepts | 0/10 | Not measured |
| Initial localization LAN | ≤5 s median | Not measured |
| Offline tracking | 20–50 m route, no API calls | Not measured |
| APK | installs and runs on test phone | Not measured |
| Position error | compare GPS vs anchor and end drift | Not measured |

Demo: open camera → show GPS → capture landmark → show verified anchor → disconnect network (leave sensors enabled) → walk route → show arrow changing and local tracking → cover camera or lose heading to show honest degraded state. Camera occlusion alone need not stop step-based tracking; explain the distinction. Record a short video and save test logs. Do not claim statistical reliability from this tiny test set.

## 9. Fallback ladder

- LAN blocked: use USB `adb reverse tcp:3000 tcp:3000` with local debug endpoint; do not weaken release network security. If unavailable, demonstrate local fixture replay explicitly labeled simulated.
- Matcher unreliable: reduce to distinctive surveyed landmarks, improve reference photos; if necessary use a printed fiducial as an explicitly labeled controlled demo, not natural landmark recognition.
- Step tracking unreliable: keep last anchor and heading-only arrow; mark movement tracking incomplete. Never invent motion.
- No usable GPS: match against all pilot references, label GPS unavailable; no false precision.
- T+12.5h integration failure: prioritize real camera matching and arrow; cut all optional features. T+20.5h freeze; package best working version and disclose failed gates.

## 10. Deliverables and handoff

`PROTOTYPE.md`, `docs/contracts/prototype.md`, `docs/status/`, source commits, `README.md` (run API, configure LAN address, build/install APK), debug APK, reference manifest, test results and demo video. Do not commit secrets or raw private imagery. Record exact device, build command, commit SHA and actual limitations. After the sprint, update `implementation.md` only with verified lessons and plan the next iteration.
