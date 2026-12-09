# HVPS — UI & Prototype Feature Specification

**Status:** Current product direction | **Sprint:** 24-hour working prototype

## 1. Scope and precedence

Read this file alongside `PROTOTYPE.md` and `implementation.md`. This file supersedes earlier UI and feature-scope decisions where they conflict. PROTOTYPE.md governs the sprint and agent workflow; implementation.md remains the long-term roadmap. The six features below are the updated prototype targets, not a guarantee that all can be completed in 24 hours. Deliver a real vertical slice first and report incomplete features explicitly.

## 2. Design direction

Create an original game-inspired navigation HUD, taking inspiration from GTA VI's information hierarchy rather than copying its assets or branding. Portrait-first 9:16 reference canvas; adapt to actual screen aspect ratio, cutouts and system insets. Camera is the main screen. Use translucent charcoal panels, white text, cyan navigation accents, amber warnings and restrained motion. Keep controls readable in daylight. No Unity, Unreal, ARCore or photorealistic rendering required.

```text
┌──────────────────────────┐
│  Turn left in 99 m       │ ← compact notice bar
│  GPS / Visual • status   │
│                          │
│      LIVE CAMERA         │
│                          │
│          ↰               │ ← heading-relative arrow
│                          │
│ ┌──────────┐             │
│ │ 2D MAP   │             │ ← draggable, tap to expand
│ │ • ━━━ ◆  │             │
│ │ 240 m    │        [≡]  │ ← menu / settings
│ └──────────┘             │
└──────────────────────────┘
```

### HUD components

| Component | Behavior |
|---|---|
| Camera | CameraX preview; permission-denied fallback to map |
| Notice bar | Finding location, scanning landmark, destination marked, turn instruction, tracking lost, offline status |
| Minimap | 2D OSM map, current estimate, destination, route line if available, remaining distance; drag and snap to safe corners; persist position |
| Direction marker | Screen-space arrow from heading and target bearing; smooth rotation; hide or flag when heading unreliable |
| Menu | Bottom corner icon; opens settings sheet; avoid collision with minimap |
| Settings | Map style, minimap position, performance mode, compass calibration guidance, sharing controls, cache management |

Tap minimap to open full map; distinguish tap from drag. Keep touch targets at least 48dp. Do not obstruct camera center. Show uncertainty and data source (GPS, visual match, estimated tracking). No fabricated confidence or turn instructions.

## 3. Full map screen

Use MapLibre Native with OSM-derived tiles and a licensed tile source. Support pan, zoom, recenter, destination selection by long press, destination details, start navigation and return to camera. Search may initially be limited to saved landmarks or coordinates. Optional 2D/2.5D toggle: pitch map approximately 45 degrees and extrude buildings where vector building data exists; use clearly approximate heights if necessary. If only raster tiles are available, use 2D or tilted flat map and label it accurately. Do not build a national tile pipeline for this sprint.

```mermaid
flowchart TD
 A[Camera HUD] -->|Tap minimap| B[Full map]
 B --> C[Select destination]
 C --> D[Route or direct bearing]
 D --> A
 B --> E[2D / 2.5D toggle]
 B --> F[Preload selected area]
 A --> G[Settings sheet]
 A --> H[Live sharing controls]
```

## 4. Six prototype features

| Feature | Minimum real implementation | Acceptance test |
|---|---|---|
| Visual positioning | GPS-filtered reference image matching using ORB, descriptor matching and geometric verification; return landmark ID and approximate position only when justified | Recognize a held-out photo of a surveyed landmark; reject unrelated photo |
| Street map / destination | OSM-derived map, long-press destination, current marker, distance; optional pedestrian route through configured routing service | Select destination and return to HUD with consistent marker and distance |
| Live location sharing | Opt-in session, random unguessable token, expiry, revoke, lightweight browser viewer polling latest location | Second device sees updates; revoked or expired link stops working |
| Landmark-based address generator | Deterministic nearest known landmark plus available street/locality data; label approximate | Known coordinate returns readable landmark-relative address; unknown data is not invented |
| Real-time direction mark | Heading-relative bearing arrow; route waypoint guidance only when a real route exists | Rotate phone and verify arrow changes; distinguish direct bearing from road navigation |
| Preload map parts | Download a small selected region using a tile source explicitly permitting offline caching; persist bounds and zoom range; show progress and storage size | Reopen selected region in airplane mode; uncached areas show unavailable state |

### Implementation notes

- Visual matching alone cannot determine precise camera pose. Store reference capture coordinates separately from landmark coordinates. Use conservative correction and GPS fallback; do not snap the user to a building centroid.
- Address example: `Near NDC Main Gate, Motijheel, Dhaka` only if supported by dataset/map metadata. Distance and direction are optional when reliable. No LLM API needed.
- Sharing: send only position, accuracy, source and timestamp; no camera frames. HTTPS for remote deployment, explicit consent, short default expiry (30 minutes), no public listing, stop button. Foreground-only sharing for MVP; local LAN demo is acceptable if clearly labeled. Do not expose an insecure local server publicly.
- Routing: use a configured permitted pedestrian routing endpoint or a small local route graph. Without routing, show straight-line distance and bearing, not turn-by-turn instructions. Never fabricate a road route.
- Preload: public standard OSM tile servers do not permit bulk/offline downloading. Use self-hosted or explicitly offline-permitted tiles. Offline maps do not imply offline routing, visual localization or live sharing. Preserve OSM attribution on all map screens.

## 5. State and architecture

```mermaid
flowchart LR
 C[CameraX] --> V[Vision API]
 G[GPS + IMU] --> P[Position state]
 V --> P
 P --> H[Camera HUD]
 P --> M[MapLibre]
 P --> S[Sharing API]
 P --> L[Landmark address]
 D[Destination / route] --> H
 D --> M
 T[Permitted tile cache] --> M
```

One shared position state: latitude, longitude, accuracyMeters (nullable), source, timestamp, trackingStatus. Destination state: coordinates, label, route geometry (optional), remaining distance, next instruction (optional). Sharing state: enabled, expiry, session URL, last update. Map cache state: region, zoom range, progress, bytes, status. Freeze contracts before parallel edits; adapt existing contracts rather than duplicating them.

Notice priority: permission/error > tracking lost > localization in progress > active route instruction > destination selected > ready. Offline indicator remains visible independently. Show stale location age. Use monotonic timestamps for sensor processing and UTC for API timestamps.

## 6. Low-end performance

Kotlin + existing Android UI toolkit (Compose or Views, do not migrate). Camera preview via hardware-backed CameraX; capture reduced-resolution frames only on demand for matching. Reuse one active map renderer where practical; pause hidden map/camera. Default 2D minimap, 2.5D only on full map and optional. Avoid heavy shadows, blur, continuous network streaming and per-frame recomposition. Target 30 fps HUD, 1–2 Hz minimap updates, 1–5 second sharing updates, bounded cache (initial 50 MB cap), and a responsive UI on the actual test phone. These are targets, not measured results. Provide low-power mode and degrade gracefully if GPU, memory or sensors are limited.

## 7. Parallel agent ownership

Use existing Git worktrees and TASKS.md. Codex GPT-6.2 low reasoning owns Android, HUD, MapLibre integration, direction state and integration. Antigravity (user-selected Argon 4 or Carbon 4) owns vision, Node.js sharing endpoints/viewer and landmark metadata/address support. Model labels are user-provided; no capability assumptions. Only lead changes shared contracts after agreement. If repository already contains modules, extend them rather than rebuilding. Two active agents initially; split further only if blocked and budget permits.

| Agent | First deliverable | Next deliverable |
|---|---|---|
| Codex | Camera HUD + map + destination state using explicit dev fixture | Direction arrow, sharing UI, cache, integration |
| Antigravity | Real vision endpoint and dataset registration | Address lookup, sharing API/viewer, tests |
| Owner | Reference photos, test phone, permitted tile source and routing decision | Field test, verify sharing on second device |

Token rules: read UI.md, assigned TASKS.md section and relevant contracts only; inspect targeted files; no full repo dumps; aim for 8K input / 2K visible output per iteration; status <=100 words; handoff <=200 words; two failed attempts then escalate. Budgets are behavioral targets, not hard platform caps. Commit small tested changes. Do not overwrite another agent's files. Remove dev fixtures from final demo paths.

## 8. 24-hour sprint priority

```mermaid
gantt
 title Prototype sprint (relative hours)
 dateFormat YYYY-MM-DD HH:mm
 axisFormat %H:%M
 section Core
 Contracts and scaffold :a, 2026-01-01 00:00, 2h
 Android HUD and map :b, after a, 6h
 Vision backend :c, after a, 6h
 section Extensions
 Direction and address :d, after b, 3h
 Sharing and cache :e, after d, 4h
 section Delivery
 Integration and field test :f, after e, 5h
 APK and buffer :g, after f, 4h
```

The chart uses a dummy date to display elapsed hours, not a calendar commitment. If behind schedule, preserve real camera/GPS/vision/destination/direction first, then address, sharing, preload and optional 2.5D. Do not claim deferred features are working. Stop adding features by hour 15. Keep last hours for real-device tests and APK packaging.

## 9. Definition of done

- Installable debug APK and documented backend startup.
- Camera HUD, draggable minimap, notice bar, menu and full-map transition work on a real phone.
- Each of six features has a pass/fail/deferred result with evidence; no fake localization or navigation.
- Test denied permissions, unknown landmark, weak GPS, stale position, offline region, sharing revoke and app restart.
- README records tile attribution, routing configuration, dataset setup, limitations and actual measured performance.

## 10. Agent launch prompts

**Codex:** Read UI.md and your assigned TASKS.md section. Reconcile scope with PROTOTYPE.md, freeze minimal contracts with Antigravity, then implement the portrait camera HUD, draggable minimap, full map, destination, direction arrow, sharing UI and permitted offline cache. Preserve existing code. Prioritize real vertical slice. Build and commit. Report blockers in <=100 words.

**Antigravity:** Read UI.md and your assigned TASKS.md section. Implement real landmark matching, approximate address lookup, opt-in expiring live location sessions and minimal browser viewer using existing backend contracts. Do not edit Android files. Test, commit and provide concise handoff. No fake matches or public insecure endpoints.
