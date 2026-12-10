# Final HVPS Competition-Focused Hybrid Localization Architecture

**Status:** Experimental prototype under active development. Codex is `ON_HOLD`; Antigravity owns `backend/` only.

## 1. Existing Implementation & Frozen Contracts
- **API (`backend/api/server.mjs`):** `GET /health`, `POST /v1/localize`, `GET /v1/address`, `POST /v1/shares`, `PUT /v1/shares/{id}/position`, `DELETE /v1/shares/{id}`, `GET /v1/view/{viewerToken}`, plus local-only `/admin` and `/qa`.
- **Frozen v1 Contract (`docs/contracts/prototype.md`):** `POST /v1/localize` returns `{requestId, status:"ok", source:"visual_vicinity", landmarkId, lat, lon, uncertaintyM, inliers}` or `no_match` / `invalid_input` / `timeout`.

## 2. Algorithm Selection, Licenses & CPU Feasibility
| Component | Algorithm / Model | License | CPU Feasibility |
|---|---|---|---|
| **Geographical Retrieval** | GPS-assisted adaptive candidate filtering | N/A | < 1 ms |
| **AI Place Retrieval (P2)** | Pretrained MixVPR (ResNet50/ConvNeXt) | MIT | ~120–250 ms/img (cached ref embeddings) |
| **Primary Classical Matcher (P0)** | SIFT + BFMatcher (L2 + Lowe's ratio 0.75) | OpenCV (Apache 2.0) | ~150–300 ms/img (cached ref descriptors) |
| **Learned Local Matcher (P0)** | Pretrained XFeat (ONNX/PyTorch CPU) | Apache 2.0 | ~80–180 ms/img (persistent worker) |
| **Benchmark Baseline** | ORB + BFMatcher (Hamming) | OpenCV (Apache 2.0) | ~40–80 ms/img |
| **Geometric Verification (P0)** | RANSAC + corner convexity + reprojection error + spatial coverage | OpenCV (Apache 2.0) | < 5 ms |
| **Continuous Tracking (P4)** | Shi-Tomasi + Lucas-Kanade + IMU complementary/EKF | OpenCV (Apache 2.0) | ~5 ms/frame |

## 3. Identified Risks & Mitigations
- **Per-request Python cold start:** Loading PyTorch/ONNX per request exceeds the 5 s timeout. *Mitigation:* Run a persistent Python worker (or local HTTP/stdio worker) that loads models once.
- **Homography determinant fragility:** `det(H[:2, :2])` rejects valid tilted/wide-angle views. *Mitigation:* Replace with projected-corner convexity/orientation check, mean reprojection error, and inlier spatial coverage.
- **Small-dataset overfitting:** Never train or fine-tune on manual QA query images.

## 4. Execution Milestones & Acceptance Criteria
- **P0 — SIFT + XFeat & Geometric Verification:** SIFT+BFMatcher primary + XFeat fallback/hybrid, mathematically valid homography verification (convexity, reprojection error, spatial spread). *Acceptance:* Unit/integration tests pass; no `det(H[:2,:2])` false rejections on valid perspective warps.
- **P1 — Multi-Reference Dataset & Benchmark UI:** Manifest supports multiple viewpoints/dates/sources/uncertainties per landmark; `/qa` compares ORB, SIFT, MixVPR, XFeat, and Hybrid with JSON export. *Acceptance:* Existing human-uploaded landmarks preserved; multi-ref upload & export work.
- **P2 — MixVPR Retrieval & Caching:** Persistent L2-normalized embedding cache, cosine similarity top-K, GPS-off fallback. *Acceptance:* Retrieval ranks candidates without blocking SIFT+XFeat if unavailable.
- **P3 — Hybrid Decision Engine & Demo Dashboard:** Explicit states (`MATCHED`, `UNCERTAIN`, `NO_MATCH`, `GPS_CONFLICT`, `INSUFFICIENT_REFERENCE_DATA`) mapped cleanly to v1 API, plus `/demo` dashboard.
- **P4 — Offline Tracking & Android Docs:** EKF/complementary fusion, monocular scale ambiguity handling, and `ANDROID_INTEGRATION.md` updates.
