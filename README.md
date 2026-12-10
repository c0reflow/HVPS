# HVPS

**Where GPS estimates, vision verifies.**

HVPS is an experimental Hybrid Visual Positioning System for ordinary Android phones. Dense buildings, narrow lanes and changing landmarks in Bangladesh motivate a navigation tool that combines GPS with visual landmark evidence and explains uncertainty.

This prototype recognizes a landmark vicinity. It does not verify precise camera coordinates. The tagline describes the intended approach, not a measured accuracy guarantee.

## Current capabilities

- Native portrait camera HUD, movable minimap, expandable map and destination selection/search.
- GPS and heading navigation independent of the backend, with local OSM walking graph and explicit direct bearing when no route exists.
- GPS-assisted or visual-only recognition, loading, cancellation, retry and conservative decision states.
- Persistent host-side SIFT/BF, XFeat, RANSAC/spatial verification and MixVPR retrieval.
- Multi-reference landmarks, estimated suggestions and fixed or adaptive candidate boundaries.
- Digest-verified offline street archives, relative camera flow and foreground location sharing.

Phone acceptance is pending. See [acceptance matrix](FINAL_ACCEPTANCE_MATRIX.md) and [limitations](docs/limitations.md). No fabricated screenshot or field accuracy percentage is included.

## Architecture

```mermaid
flowchart TD
    A[Android image and optional GPS] --> B[Persistent localization API]
    B --> C[Candidate retrieval]
    C --> D[SIFT XFeat and geometry]
    B --> E[MixVPR fallback]
    E --> D
    D --> F[Landmark vicinity or rejection]
    F --> A
    A --> G[Local GPS navigation and relative tracking]
```

SIFT/BF supplies classical matching, XFeat learned local evidence, MixVPR global retrieval, and RANSAC/spatial checks geometric evidence. GPS alone cannot establish recognition. Ranking scores are uncalibrated. Automatic retrieval starts at max(100m, 2 × reported GPS accuracy); a manual boundary stays fixed. Search radius is not positioning accuracy.

See [architecture](docs/architecture/CURRENT.md), [API](docs/api/LOCALIZATION.md), [model installation](models/README.md) and [evidence](benchmarks/README.md).

## Installation

Use Node 22+, Python, JDK 17 and Android SDK 35/build-tools 36. See [complete setup](docs/setup/INSTALL.md).

```powershell
python -m venv backend/.venv
backend/.venv/Scripts/python.exe -m pip install -r backend/requirements.txt
./start-prototype.ps1 -DatasetDir 'D:/my-authorized-survey'
cd android
./gradlew.bat --no-daemon :app:assembleDebug
```

Models and authorized survey images are installed separately. No paid map service is required. Empty survey coverage returns an explicit insufficient-data decision. build-offline.ps1 reuses existing Gradle/compiler caches; it is not a fresh-machine dependency installer.

## Test and demonstration

```powershell
node --test checks/worker-safety.mjs
node --test --test-concurrency=1 backend/api/server.test.mjs checks/hybrid-decisions.mjs checks/android-fixture-server.test.mjs
backend/.venv/Scripts/python.exe -m unittest discover -s backend/vision -p test_release_contract.py -v
node checks/production-pilot.mjs
```

Run heavy suites sequentially on low-memory computers. [Device tests](DEVICE_TEST.md) govern physical acceptance. Synthetic and laptop-screen tests demonstrate engineering behavior and visual feasibility, not measured geographic accuracy.

## Repository

| Path | Purpose |
|---|---|
| android/ | Native app and host navigation checks |
| backend/api/ | HTTP service, admin and manual QA |
| backend/vision/ | Retrieval, matching, geometry and persistent worker |
| backend/positioning/ | Positioning support |
| checks/ | Integration regressions and explicit fixture service |
| datasets/, models/ | Authorized data and model initialization |
| docs/, benchmarks/ | Setup, contracts, limitations and evidence |

Contributions from Codex and Antigravity are preserved in source history and the integration audit. No unverified team names are added. See [changes](CHANGELOG.md) and [roadmap](docs/roadmap.md).

## Publication and rights

Proposed destination: **c0reflow/HVPS**, pending owner approval. Nothing has been pushed. Original HVPS code has not been assigned an open-source license. Model/image rights and historical local paths require review before publication. Read [third-party notices](THIRD_PARTY_NOTICES.md), [security](SECURITY.md) and [release report](FINAL_RELEASE_REPORT.md).
