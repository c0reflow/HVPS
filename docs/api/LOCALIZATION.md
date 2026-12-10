# Localization contract

`POST /v1/localize` accepts multipart image (JPEG, maximum 2MB), requestId, optional lat/lon/accuracyM, gpsFilter, minRadiusM (10–5000), adaptiveRadius and optional debug.

| Field | Meaning |
|---|---|
| decisionState | MATCHED, UNCERTAIN, NO_MATCH, GPS_CONFLICT, INSUFFICIENT_REFERENCE_DATA |
| gpsConflict | Visual evidence disagrees with GPS; navigation position stays unchanged |
| searchRadiusM / candidateCount | Actual retrieval boundary and candidates reported by matcher |
| algorithmsExecuted | Algorithms executed for this request |
| modelAvailability | Models available in the running persistent worker |
| latencyMs | Backend request processing time, not a positioning accuracy measure |
| rejectionReason | Diagnostic rejection reason, where provided |
| lat / lon / uncertaintyM | Recognized landmark vicinity and estimated uncertainty, never precise camera pose |
| possibleLandmark / rankedCandidates | Estimated visual suggestions; rankingScore is uncalibrated |

Health, address and sharing routes remain as documented in docs/contracts/prototype.md. Offline-package returns supported:false and status:metadata_only. Do not treat this as a completed descriptor download. HTTP 400 invalid_input, 503 busy and 504 timeout require distinct recovery messages. Android retains retry and cancellation.

`/qa` and `/admin` are local administrative tools, not public endpoints. QA exports production localizeResponse alongside individual method comparisons. Comparison cold-start latency is not the production persistent-worker latency. No field benchmark or universal accuracy percentage is established.
