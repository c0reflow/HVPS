# HVPS Backend Manual QA Guide

**Verification Status:** Pending human operator confirmation. No module is marked manually verified until confirmed by the operator.

## 1. Local URLs (Default Port `8080`)
- **Health Endpoint:** `http://127.0.0.1:8080/health`
- **Dataset Administration Panel:** `http://127.0.0.1:8080/admin` (loopback-only by default)
- **Localization QA Interface:** `http://127.0.0.1:8080/qa` (loopback-only by default)
- **Location Sharing Viewer:** `http://127.0.0.1:8080/v1/view/<viewerToken>` (returned as `viewerUrl` by `POST /v1/shares`)

## 2. PowerShell API Test Commands

### Health Check
```powershell
Invoke-RestMethod -Uri "http://127.0.0.1:8080/health" -Method Get
```
Expected: `200 OK` with `status: "ok"`, `landmarks` count, and `datasetReady` boolean.

### Visual Localization (`POST /v1/localize`)
```powershell
curl.exe -i -X POST "http://127.0.0.1:8080/v1/localize" `
  -F "requestId=qa-cli-1" `
  -F "lat=23.7301" `
  -F "lon=90.4201" `
  -F "accuracyM=15" `
  -F "image=@C:\path\to\query.jpg;type=image/jpeg"
```
Expected:
- Empty dataset or non-matching photo: `200` `{ "requestId": "qa-cli-1", "status": "no_match" }`
- Matching landmark: `200` `{ "requestId", "status": "ok", "source": "visual_vicinity", "landmarkId", "lat", "lon", "uncertaintyM", "inliers" }`
- Invalid/non-JPEG/oversized (>2 MB) input: `400` `{ "status": "invalid_input" }`
- Worker timeout (>5 s): `504` `{ "status": "timeout" }`

### Address Lookup (`GET /v1/address`)
```powershell
Invoke-RestMethod -Uri "http://127.0.0.1:8080/v1/address?lat=23.7301&lon=90.4201" -Method Get
```
Expected: `200` `{ "status": "ok", "label", "landmarkId", "approximate": true }` when within landmark coverage, `{ "status": "unknown" }` outside coverage, or `400` for invalid coordinates.

### Live Location Sharing Lifecycle
```powershell
# 1. Create share
$share = Invoke-RestMethod -Uri "http://127.0.0.1:8080/v1/shares" -Method Post
$share

# 2. View before first update (JSON)
Invoke-RestMethod -Uri "http://127.0.0.1:8080/v1/view/$($share.viewerToken)?format=json" -Method Get

# 3. Publish position fix
$body = @{
  lat = 23.7302; lon = 90.4202; accuracyMeters = 10
  source = "visual_vicinity"; timestamp = (Get-Date).ToUniversalTime().ToString("o")
} | ConvertTo-Json
Invoke-WebRequest -Uri "http://127.0.0.1:8080/v1/shares/$($share.id)/position" -Method Put `
  -Headers @{ Authorization = "Bearer $($share.writeToken)" } -ContentType "application/json" -Body $body

# 4. View updated position
Invoke-RestMethod -Uri "http://127.0.0.1:8080/v1/view/$($share.viewerToken)?format=json" -Method Get

# 5. Revoke share
Invoke-WebRequest -Uri "http://127.0.0.1:8080/v1/shares/$($share.id)" -Method Delete `
  -Headers @{ Authorization = "Bearer $($share.writeToken)" }

# 6. Verify revoked token returns 404
try { Invoke-WebRequest -Uri "http://127.0.0.1:8080/v1/view/$($share.viewerToken)" } catch { $_.Exception.Response.StatusCode.value__ }
```

## 3. Acceptance Criteria
- Server starts cleanly with an empty `backend/data/survey` directory (no synthetic landmarks loaded).
- `/admin` allows uploading real reference JPEGs, picking coordinates on OSM, detecting duplicate images (`409`), and rebuilding descriptors.
- `/qa` reports HTTP status, latency (ms), and raw JSON for `POST /v1/localize`.
- All invalid inputs, unknown addresses, and expired/revoked share tokens fail with expected status codes (`400`, `unknown`, `404`).
