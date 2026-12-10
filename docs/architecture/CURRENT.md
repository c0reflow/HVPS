# Current implementation

```mermaid
flowchart TD
    A[Android camera GPS and sensors] --> B[Node API]
    B --> C[Persistent Python worker]
    C --> D[GPS candidate retrieval]
    D --> E[SIFT XFeat and geometry]
    E --> F[Landmark vicinity decision]
    C --> G[MixVPR fallback]
    G --> F
    F --> A
    A --> H[Local pedestrian graph and relative tracking]
```

GPS remains the geographic navigation position. Recognition is a separate landmark vicinity or estimated suggestion. A geometric image match is not verified camera coordinates. Ranking scores are not calibrated probabilities.

Automatic retrieval starts at max(100m, 2 × reported GPS accuracy) and may expand. A manually selected 10–5000m boundary is fixed and does not invoke global out-of-radius fallback. Visual-only requests omit GPS. MixVPR retrieves candidates; SIFT/BF and XFeat provide local evidence with RANSAC/spatial checks. Conservative UNCERTAIN and NO_MATCH are expected.

Worker messages have unique correlation IDs, generation guards and execution deadlines. Startup has its own deadline. Old process output cannot satisfy a new request. Client cancellation disconnects the Android call; server work can finish or time out, while subsequent results remain independently correlated.

Offline map packages contain raw OSM streets with a digest-verified archive and local walking graph. They do not contain binary visual descriptors or full raster basemaps. The backend metadata_only response is explicitly unsupported for offline recognition.

The Android folder was renamed with Git history preserved. Backend modules remain together to avoid import/model-path regressions; empty architecture folders were not created. Historical implementation.md and backend/FINAL_HVPS_ARCHITECTURE.md contain goals and older estimates, not current acceptance evidence.
