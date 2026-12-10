# HVPS Backend Integration Guide (For Android / Codex)

## 1. Startup & Network Access
- **Android Emulator:** `http://10.0.2.2:8080`
- **Physical Test Device (LAN):** `http://<HOST-LAN-IP>:8080` (do NOT use `127.0.0.1` on Android).
- **Start Command:**
```powershell
cd backend
$env:HOST="0.0.0.0"
$env:PORT="8080"
$env:HVPS_PUBLIC_ORIGIN="http://<HOST-LAN-IP>:8080"
npm start
```

## 2. Dependencies
- Node.js `>= 22` (zero external npm packages)
- Python 3.14+ in `backend/.venv` with `opencv-python-headless`, `numpy`, `torch` (CPU), `torchvision` (CPU), `tqdm`.

## 3. API Endpoints & Schemas
- `GET /health` -> `200 { status: "ok", timestamp, landmarks, datasetReady }`
- `POST /v1/localize` (multipart `requestId`, `image` JPEG <= 2 MB; optional `lat`, `lon`, `accuracyM`, `gpsFilter` [default `true`], `minRadiusM` [default `100`], `adaptiveRadius` [default `true`]):
  - `200 { requestId, status: "ok", source: "visual_vicinity", landmarkId, lat, lon, uncertaintyM, inliers }`
  - `200 { requestId, status: "no_match" }`
  - `400 { requestId, status: "invalid_input" }`
  - `503 { requestId, status: "busy" }` (concurrency limit)
  - `504 { requestId, status: "timeout" }` (5 s worker timeout)
- `GET /v1/address?lat=&lon=` -> `200 { status: "ok", label, landmarkId, approximate: true }` or `{ status: "unknown" }` (`400` invalid coords)
- `POST /v1/shares` -> `201 { id, writeToken, viewerToken, viewerUrl, expiresAt }`
- `PUT /v1/shares/{id}/position` (Bearer `writeToken`, `{ lat, lon, accuracyMeters, source, timestamp }`) -> `204` (`400`/`401`/`404`)
- `DELETE /v1/shares/{id}` (Bearer `writeToken`) -> `204`
- `GET /v1/view/{viewerToken}` -> `200 { position, expiresAt }` (JSON) or HTML viewer; `404` if invalid/revoked/expired.

## 4. Offline Tracking Integration
See `backend/positioning/ANDROID_INTEGRATION.md` and reference modules `backend/positioning/visual_odometry.py` and `backend/positioning/hybrid_engine.py`.

## 5. Known Limitations
- CPU-only XFeat inference takes ~4–7 s cold/warm; GPU acceleration is a future objective.
- Monocular VO has unit-scale ambiguity (`scaleKnown = false`); use step-based dead reckoning for metric displacement.
- Do not generalize synthetic test results into real-world accuracy claims.
