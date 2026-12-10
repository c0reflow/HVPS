<p align="center"><img src="assets/banner.svg" alt="HVPS — Hybrid Visual Positioning System" width="100%"></p>

<p align="center">
  <img alt="Status" src="https://img.shields.io/badge/status-competition%20prototype-2563eb?style=flat-square">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android-3DDC84?style=flat-square&logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white">
  <img alt="Node.js" src="https://img.shields.io/badge/Node.js-339933?style=flat-square&logo=nodedotjs&logoColor=white">
  <img alt="Python" src="https://img.shields.io/badge/Python-3776AB?style=flat-square&logo=python&logoColor=white">
  <img alt="OpenCV" src="https://img.shields.io/badge/OpenCV-5C3EE8?style=flat-square&logo=opencv&logoColor=white">
  <img alt="PyTorch" src="https://img.shields.io/badge/PyTorch-EE4C2C?style=flat-square&logo=pytorch&logoColor=white">
  <img alt="Mapping" src="https://img.shields.io/badge/maps-OpenStreetMap-7EBC6F?style=flat-square&logo=openstreetmap&logoColor=white">
  <img alt="Research" src="https://img.shields.io/badge/vision-MixVPR%20%2B%20XFeat-155e75?style=flat-square">
  <img alt="Backend tests" src="https://img.shields.io/badge/reported%20backend%20tests-13%2F13-238636?style=flat-square">
  <a href="https://github.com/c0reflow"><img alt="Team" src="https://img.shields.io/badge/team-c0reflow-181717?style=flat-square&logo=github"></a>
</p>

<p align="center"><b>Where GPS estimates, vision verifies.</b></p>
<p align="center">A Bangladesh-focused hybrid positioning and pedestrian navigation prototype combining geographic context, visual landmark recognition and on-device motion tracking.</p>
<p align="center"><a href="#the-problem">Problem</a> · <a href="#system-architecture">Architecture</a> · <a href="#localization-algorithm">Algorithms</a> · <a href="#experimental-results">Results</a> · <a href="#future-vision">Vision</a> · <a href="#contribution">Contribute</a></p>

> [!NOTE]
> HVPS is an active competition prototype, not a production navigation service. Landmark recognition estimates a reference vicinity, not a surveyed camera pose. Final Android integration and physical-device accuracy validation remain pending.

## Table of contents

- [The problem](#the-problem)
- [Our approach](#our-approach)
- [Capabilities](#capabilities)
- [System architecture](#system-architecture)
- [Localization algorithm](#localization-algorithm)
- [Multi-reference database](#multi-reference-database)
- [Android experience](#android-experience)
- [Experimental results](#experimental-results)
- [Getting started](#getting-started)
- [API overview](#api-overview)
- [Future vision](#future-vision)
- [Privacy and limitations](#privacy-and-limitations)
- [Contribution](#contribution)
- [Credits and acknowledgements](#credits-and-acknowledgements)
- [License](#license)

## The problem

GPS is indispensable, but an estimated position is not always the correct street. Signal obstruction and multipath reflections can introduce errors in dense urban environments. In Bangladesh, closely spaced roads, narrow lanes and complex intersections mean that even a modest horizontal error can lead to incorrect street-level guidance.

<p align="center"><img src="assets/urban-positioning.svg" alt="Illustration of a GPS estimate on a parallel street" width="100%"></p>

HVPS investigates whether visual evidence can help distinguish nearby locations without replacing GPS or requiring dedicated AR hardware.

## Our approach

**Geographic context narrows the search. Visual evidence verifies candidates. Local sensors support continuity.**

| Layer | Responsibility |
|---|---|
| GPS / GNSS | Approximate location and uncertainty-aware candidate retrieval |
| MixVPR | Global visual descriptor retrieval and candidate ranking |
| SIFT + BFMatcher | Classical local feature matching |
| XFeat | Learned local feature verification |
| RANSAC | Robust geometric consistency checks |
| Hybrid decision engine | Landmark-level ranking, ambiguity and conflict handling |
| Device tracking | Relative optical flow, heading and step-based motion estimates |
| OSM mapping | Street visualization and pedestrian routing |

## Capabilities

| Capability | Prototype status |
|---|---|
| GPS-assisted and visual-only recognition | Backend implemented |
| Multiple images per landmark | Backend implemented (A-018) |
| GPS-weighted ranking | Backend implemented (A-018), integration review pending |
| Persistent inference worker | A-017 independently tested by Codex |
| Camera HUD, minimap, destination controls | Android candidate implementation reported |
| Downloaded street navigation | Android candidate implementation reported |
| Relative optical flow and sensor heading | Fallback implementation; metric scale unknown |
| Offline geographic visual relocalization | Not supported; package metadata only |
| Native CameraX / MapLibre Native / OpenCV Android | Dependency recovery pending at last verified report |
| Nationwide coverage / precise camera pose | Future research |

## System architecture

```mermaid
flowchart TD
    A[Android camera] --> B[Selected image]
    G[GPS and accuracy] --> C[Node.js localization API]
    B --> C
    C --> D[Persistent Python worker]
    D --> E[Adaptive candidate retrieval]
    DB[(Multi-reference landmark database)] --> E
    E --> F[MixVPR retrieval and ranking]
    F --> H[SIFT and XFeat matching]
    H --> I[RANSAC and geometry checks]
    I --> J[Landmark aggregation and GPS ranking]
    J --> K[Decision and uncertainty]
    K --> L[Android navigation HUD]
    G --> L
    A --> M[Local relative optical flow]
    N[IMU and step sensors] --> M
    M --> L
    O[(OSM street data)] --> L
```

The server processes selected localization images rather than requiring continuous video streaming. Local tracking and map navigation remain separate from absolute visual recognition.

## Localization algorithm

### 1. Adaptive geographic retrieval

The initial search radius is `max(100 m, 2 × reported GPS horizontal accuracy)`. If needed, the existing pipeline can expand its search and use bounded global retrieval. Visual-only mode omits GPS weighting. The radius is a search policy, not a guarantee of GPS error bounds.

### 2. Global and local visual matching

MixVPR generates global descriptors for visual retrieval. SIFT and XFeat establish local correspondences. RANSAC estimates a homography and rejects inconsistent correspondences. The verifier checks inlier support, reprojection error, projected boundary validity and spatial spread across both images. The current standard coverage floor is 4% on each image; borderline SIFT evidence requires additional verification.

### 3. Landmark-level fusion

A-018 introduces configurable ranking weights, initially:

$$S = 0.65V + 0.35G$$

`V` is normalized visual evidence and `G` is GPS proximity evidence accounting for uncertainty. Scores are ranking signals, not calibrated probabilities. Aggregate by the best verified reference per landmark, not by the number of uploaded images. GPS proximity alone must not confirm a visual match.

```mermaid
flowchart TD
    A[Query image and optional GPS] --> B{Usable GPS?}
    B -->|Yes| C[Adaptive regional candidates]
    B -->|No| D[Visual retrieval]
    C --> E[Rank reference images]
    D --> E
    E --> F[Local matching and geometric verification]
    F --> G[Aggregate by landmark ID]
    G --> H[Rank candidates and assess ambiguity]
    H --> I{Evidence and consistency}
    I -->|Strong and consistent| J[MATCHED]
    I -->|Ambiguous or weak| K[UNCERTAIN]
    I -->|Conflicting GPS| L[GPS_CONFLICT]
    I -->|No adequate match| M[NO_MATCH]
    I -->|Missing references| N[INSUFFICIENT_REFERENCE_DATA]
```

### 4. Local continuation

The Android fallback uses Shi–Tomasi / Lucas–Kanade relative pixel flow, device heading and step-based estimates. Monocular pixel flow has unknown metric scale; it is not a complete visual-inertial odometry solution. Tracking loss must be surfaced rather than silently inventing a position.

## Multi-reference database

```mermaid
flowchart LR
    A[One landmark ID] --> B[Front view]
    A --> C[Side view]
    A --> D[Different lighting]
    A --> E[Historical appearance]
    B --> F[Independent descriptors]
    C --> F
    D --> F
    E --> F
    F --> G[Best verified reference]
    G --> H[One landmark candidate]
```

Multiple references help accommodate viewpoint and appearance changes without lowering geometric thresholds. The admin interface supports individual reference thumbnails and removal with descriptor cache rebuilding. Reference coordinates describe the landmark or observation vicinity, not every possible camera position.

## Android experience

```mermaid
flowchart LR
    A[Camera HUD] --> B[Draggable minimap]
    B --> C[Full map]
    C --> D[Select destination]
    D --> E[Start or pause guidance]
    E --> A
    C --> F[Save street region]
    F --> G[Offline street navigation]
```

The portrait-first HUD is designed around a live camera view, heading-relative guidance, compact status indicators and a map that expands when needed. GPS and recognized landmark vicinity are displayed separately. Offline street navigation is distinct from offline visual recognition.

## Experimental results

The following are manual individual-matcher diagnostics on registered NDC gate imagery, not a field positioning accuracy benchmark. T07 is a logo-only negative for gate identity; T02 is a different-angle positive; the temporal sample is a changed-appearance positive.

| Matcher | T07 negative | T02 positive | Temporal change | Mean latency |
|---|---|---|---|---:|
| ORB + BF | Rejected | Rejected | Rejected | 258 ms |
| SIFT + BF | Rejected | Accepted | Rejected | 298 ms |
| SIFT + FLANN | Rejected | Rejected | Rejected | 385 ms |
| XFeat | Rejected | Accepted | Rejected | 10.76 s |

<p align="center"><img src="assets/benchmark.svg" alt="Mean matcher latency on three manual diagnostic samples" width="100%"></p>

AKAZE was unavailable in the tested OpenCV build. These samples predate A-018 and do not establish its accuracy. The latest reported A-018 backend suite passed 13/13 tests; A-017 independently passed six worker safety checks and five localization scenarios. Codex reported 13 GPS guidance checks and seven offline archive checks for its Android 0.1.2 candidate. Final A-018 Android integration remains to be verified.

## Getting started

### Prerequisites

- Node.js and Python environment with the repository's pinned dependencies and model weights.
- JDK 17, Android SDK and the existing Gradle wrapper for Android builds.
- Android device (candidate minimum API 23), camera/location permissions and reachable backend.

Use the repository's actual startup instructions and dependency manifests; the following are entry-point examples, not a verified fresh-install procedure.

```bash
# From the directory containing the backend entry point
node server.mjs
```

The reported development server listens on port `8080`. Open `http://127.0.0.1:8080/admin` to manage references and `/qa` for diagnostic comparisons. On a physical phone, use the host computer's reachable LAN address rather than localhost. Do not expose the development admin interface to the public internet.

For Android, consult `DEPENDENCY_RECOVERY.md`, `FINAL_REPORT.md` and `DEVICE_TEST.md` in the integration workspace where available. Preserve the tested fallback build when native dependencies cannot be resolved. APK release hashes and installation instructions should be published only after final verification.

## API overview

| Endpoint | Purpose |
|---|---|
| `GET /health` | Service health |
| `POST /v1/localize` | Visual localization with optional GPS context |
| `/v1/address` | Landmark address lookup |
| `GET /v1/offline-package` | Reference metadata; currently `supported: false`, `status: metadata_only` |
| `/admin` | Reference management |
| `/qa` | Diagnostic comparison and production response export |

Localization telemetry includes `decisionState`, `searchRadiusM`, `candidateCount`, `algorithmsExecuted`, `modelAvailability`, `visualScore`, `gpsScore`, `combinedScore`, `matchedReferenceId` and rejection details when available. Consult the current API implementation for the exact request schema.

## Future vision

### A database that evolves with the city

```mermaid
flowchart TD
    A[Appropriately licensed street imagery] --> D[Ingestion and provenance]
    B[Targeted 360 degree mapping] --> D
    C[Opt-in user contributions] --> D
    D --> E[Privacy filtering and deduplication]
    E --> F[Independent geotag validation]
    F --> G[Descriptor extraction and versioning]
    G --> H[(Updated reference database)]
    H --> I[Broader coverage and fresher references]
```

- **Existing imagery:** evaluate Mapillary and other licensed sources for automated reference expansion. Google Street View would require appropriate separate rights for independent visual indexing; ordinary API access is not assumed sufficient.
- **Targeted capture:** use Insta360 or similar cameras to map overlooked lanes and pedestrian paths, particularly in Dhaka.
- **Community-assisted updates:** with explicit consent, collect selected frames, GPS fixes and uncertainty, HVPS estimates and confidence. Validate independently before adding references; estimated positions must not become ground truth automatically.
- **Research roadmap:** surveyed reference packages, offline visual relocalization, metric visual-inertial tracking, field evaluation and scalable inference.

These are proposed capabilities, not features of the current prototype.

## Privacy and limitations

Request explicit consent for contributions; minimize image collection, blur faces and plates, retain provenance and support deletion. Do not upload private imagery or credentials. Dataset licensing and third-party terms must be checked before redistribution. No measured improvement in absolute geographic accuracy, nationwide coverage or guaranteed street identification is claimed. CPU inference can take several seconds; physical-device reliability is still unverified.

## Contribution

HVPS is developed by **[c0reflow](https://github.com/c0reflow)**, our team GitHub identity.

Contributions and collaboration should be coordinated with the team. Where repository access permits, open an issue describing the change, work on an isolated branch, add reproducible tests and submit a pull request for review. Keep reference and test images separate, document data provenance, and report actual results rather than estimated performance. Do not commit private datasets, secrets or unlicensed imagery.

## Credits and acknowledgements

| Resource | Role |
|---|---|
| [MixVPR](https://github.com/amaralibey/MixVPR) — Ali-bey et al. | Global visual place recognition; [paper](https://arxiv.org/abs/2301.08250) |
| [XFeat](https://github.com/verlab/accelerated_features) — Potje et al. | Learned local features; [paper](https://arxiv.org/abs/2404.19174) |
| [OpenCV](https://opencv.org/) | SIFT, ORB, BFMatcher, FLANN, RANSAC and computer vision utilities |
| [PyTorch](https://pytorch.org/) and [timm](https://github.com/huggingface/pytorch-image-models) | Model inference and backbone utilities |
| [Python](https://www.python.org/) and [NumPy](https://numpy.org/) | Vision worker and numerical computation |
| [Node.js](https://nodejs.org/) | Backend orchestration and HTTP service |
| [Android](https://developer.android.com/), [Kotlin](https://kotlinlang.org/), [Gradle](https://gradle.org/) and [OpenJDK](https://openjdk.org/) | Mobile platform and build tooling |
| [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) | Street map data; attribution and ODbL obligations apply |
| [MapLibre](https://maplibre.org/) | Optional GL JS map renderer; native integration planned |
| [CameraX](https://developer.android.com/media/camera/camerax) | Planned native camera integration |
| [Mapillary](https://www.mapillary.com/), [Google Street View](https://developers.google.com/maps/documentation/streetview/overview), [Insta360](https://www.insta360.com/) | Proposed future imagery sources and capture equipment, not current dataset providers |
| [Mermaid](https://mermaid.js.org/) and [Shields.io](https://shields.io/) | Documentation diagrams and badges |
| [OpenAI Codex](https://openai.com/codex/), [ChatGPT](https://chatgpt.com/) and [Google Antigravity](https://antigravity.google/) | AI-assisted development, review and documentation |

Thanks to the original algorithm researchers: David Lowe (SIFT), Ethan Rublee and colleagues (ORB), Martin Fischler and Robert Bolles (RANSAC), Jianbo Shi and Carlo Tomasi (feature selection), Bruce Lucas and Takeo Kanade (optical flow), and Marius Muja and David Lowe (FLANN). Third-party software and model weights retain their respective licenses. No affiliation or endorsement is implied.

## License

The project license has not been confirmed for this README. Consult the repository's actual LICENSE and team permissions before copying, modifying or redistributing project code. Third-party code, weights, map data and imagery have separate terms.

---

<p align="center"><b>HVPS · Built for complex streets. Designed to evolve.</b><br><a href="https://github.com/c0reflow">c0reflow</a> · Bangladesh</p>
