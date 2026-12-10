# HVPS Backend

Local Node.js API + CPU-only Python/OpenCV ORB+RANSAC visual localization engine.

## Environment Variables
- `HOST` (default `0.0.0.0`)
- `PORT` (default `8080`)
- `HVPS_DATASET_DIR` (default `backend/data/survey`)
- `HVPS_MANIFEST_PATH` (default `<HVPS_DATASET_DIR>/manifest.json`)
- `HVPS_CACHE_PATH` (default `<HVPS_DATASET_DIR>/descriptors_cache.npz`)
- `HVPS_PYTHON_BIN` (default `backend/.venv/Scripts/python.exe` on Windows, `backend/.venv/bin/python` on Unix)
- `HVPS_PUBLIC_ORIGIN` (optional, e.g. `http://192.168.1.50:8080` so `viewerUrl` uses the LAN origin)

## LAN Startup
```powershell
cd backend
$env:HOST="0.0.0.0"
$env:PORT="8080"
$env:HVPS_PUBLIC_ORIGIN="http://<YOUR-LAN-IP>:8080"
npm start
```
If no survey manifest exists yet, the server starts cleanly and returns `no_match` / `unknown` until landmarks are added.

## Tests
```powershell
cd backend
npm test
```
