import http from "node:http";
import { execFile, spawn } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import fsp from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { Readable } from "node:stream";
import { fileURLToPath } from "node:url";
import { createAdminHandler } from "./admin.mjs";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const BACKEND_ROOT = path.resolve(__dirname, "..");

const DEFAULT_DATASET_DIR = process.env.HVPS_DATASET_DIR ?? path.join(BACKEND_ROOT, "data", "survey");
const DEFAULT_MANIFEST = process.env.HVPS_MANIFEST_PATH ?? path.join(DEFAULT_DATASET_DIR, "manifest.json");
const DEFAULT_CACHE = process.env.HVPS_CACHE_PATH ?? path.join(DEFAULT_DATASET_DIR, "descriptors_cache.npz");
const DEFAULT_PYTHON = process.env.HVPS_PYTHON_BIN ?? (process.platform === "win32"
  ? path.join(BACKEND_ROOT, ".venv", "Scripts", "python.exe")
  : path.join(BACKEND_ROOT, ".venv", "bin", "python"));

const MAX_IMAGE_BYTES = 2 * 1024 * 1024;
const WORKER_TIMEOUT_MS = Number(process.env.HVPS_WORKER_TIMEOUT_MS ?? 15000);
const SHARE_TTL_MS = 30 * 60 * 1000;
const VALID_SOURCES = new Set(["gps", "visual_vicinity", "dead_reckoning"]);

function haversineM(lat1, lon1, lat2, lon2) {
  const r = 6371000;
  const p1 = (lat1 * Math.PI) / 180;
  const p2 = (lat2 * Math.PI) / 180;
  const dp = ((lat2 - lat1) * Math.PI) / 180;
  const dl = ((lon2 - lon1) * Math.PI) / 180;
  const a = Math.sin(dp / 2) ** 2 + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) ** 2;
  return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function isValidCoord(lat, lon) {
  return Number.isFinite(lat) && Number.isFinite(lon) && lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180;
}

function sendJson(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Content-Length": Buffer.byteLength(body),
  });
  res.end(body);
}

function sendHtml(res, status, html) {
  res.writeHead(status, {
    "Content-Type": "text/html; charset=utf-8",
    "Content-Length": Buffer.byteLength(html),
  });
  res.end(html);
}

function loadLandmarks(manifestPath) {
  if (!fs.existsSync(manifestPath)) return [];
  const raw = JSON.parse(fs.readFileSync(manifestPath, "utf-8"));
  return Array.isArray(raw) ? raw : raw.landmarks ?? [];
}

function renderViewerHtml(viewerToken) {
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>HVPS Live Location</title>
  <style>
    body { font-family: system-ui, sans-serif; max-width: 520px; margin: 2rem auto; padding: 0 1rem; color: #111; }
    .card { border: 1px solid #ddd; border-radius: 8px; padding: 1rem; background: #fafafa; }
    .muted { color: #666; font-size: 0.9rem; }
    code { background: #eee; padding: 0.15rem 0.35rem; border-radius: 4px; }
  </style>
</head>
<body>
  <h2>HVPS Live Location</h2>
  <div id="status" class="card">Loading…</div>
  <script>
    const token = ${JSON.stringify(viewerToken)};
    const el = document.getElementById("status");
    async function refresh() {
      try {
        const r = await fetch("/v1/view/" + encodeURIComponent(token) + "?format=json", {
          headers: { "Accept": "application/json" }
        });
        if (!r.ok) {
          el.innerHTML = "<strong>Session unavailable</strong><p class='muted'>Expired or revoked.</p>";
          return;
        }
        const data = await r.json();
        if (!data.position) {
          el.innerHTML = "<strong>Waiting for first location fix…</strong><p class='muted'>Expires: " + data.expiresAt + "</p>";
          return;
        }
        const p = data.position;
        el.innerHTML =
          "<div><strong>Coordinates:</strong> <code>" + p.lat.toFixed(6) + ", " + p.lon.toFixed(6) + "</code></div>" +
          "<div><strong>Source:</strong> " + p.source + "</div>" +
          "<div><strong>Accuracy:</strong> " + (p.accuracyMeters ?? "n/a") + " m</div>" +
          "<div><strong>Updated:</strong> " + p.timestamp + "</div>" +
          "<p class='muted'>Expires: " + data.expiresAt + "</p>";
      } catch (e) {
        el.textContent = "Connection error.";
      }
    }
    refresh();
    setInterval(refresh, 3000);
  </script>
</body>
</html>`;
}

export function createServer(options = {}) {
  const manifestPath = options.manifestPath ?? DEFAULT_MANIFEST;
  const cachePath = options.cachePath ?? DEFAULT_CACHE;
  const pythonBin = options.pythonBin ?? DEFAULT_PYTHON;
  const matcherScript = path.join(BACKEND_ROOT, "vision", "matcher.py");
  const workerScript = options.workerScript ?? path.join(BACKEND_ROOT, "vision", "worker_server.py");
  const usePersistentWorker = options.usePersistentWorker ?? true;
  const shareTtlMs = options.shareTtlMs ?? SHARE_TTL_MS;
  const workerTimeoutMs = options.workerTimeoutMs ?? WORKER_TIMEOUT_MS;
  const publicOrigin = (options.publicOrigin ?? process.env.HVPS_PUBLIC_ORIGIN ?? "").replace(/\/+$/, "");

  let landmarks = loadLandmarks(manifestPath);
  const shares = new Map();
  let activeLocalize = 0;
  const maxConcurrentLocalize = options.maxConcurrentLocalize ?? 2;

  const handleAdmin = createAdminHandler({
    manifestPath,
    cachePath,
    pythonBin,
    importerScript: path.join(BACKEND_ROOT, "vision", "importer.py"),
    adminToken: options.adminToken ?? process.env.HVPS_ADMIN_TOKEN ?? "",
    getLandmarks: () => landmarks,
    setLandmarks: (next) => { landmarks = next; },
  });

  function getActiveShareById(id) {
    const share = shares.get(id);
    if (!share || share.revoked || Date.now() > share.expiresAtMs) return null;
    return share;
  }

  function getActiveShareByViewer(viewerToken) {
    for (const share of shares.values()) {
      if (share.viewerToken === viewerToken) {
        if (share.revoked || Date.now() > share.expiresAtMs) return null;
        return share;
      }
    }
    return null;
  }

  async function readJsonBody(req) {
    const chunks = [];
    for await (const chunk of req) chunks.push(chunk);
    const text = Buffer.concat(chunks).toString("utf-8");
    return JSON.parse(text);
  }

  let workerProc = null;
  let workerReady = false;
  let workerBuf = "";
  let workerActive = null;
  let serverClosing = false;
  const workerQueue = [];

  function pumpWorkerQueue() {
    if (serverClosing || workerActive || workerQueue.length === 0) return;
    const proc = ensureWorker();
    // Model/process initialization has its own bounded deadline. Do not spend
    // a request's execution timeout waiting for a replacement worker to start.
    if (proc && !workerReady) return;
    const next = workerQueue.shift();
    if (!proc || !proc.stdin || !proc.stdin.writable) {
      next.reject(new Error("worker_unavailable"));
      pumpWorkerQueue();
      return;
    }
    const timer = setTimeout(() => {
      if (workerActive && workerActive.id === next.id) {
        const timedOut = workerActive;
        workerActive = null;
        if (workerProc === proc) {
          workerProc = null;
          workerReady = false;
          try { proc.kill(); } catch {}
        }
        timedOut.reject(Object.assign(new Error("timeout"), { code: "TIMEOUT" }));
        pumpWorkerQueue();
      }
    }, workerTimeoutMs);
    workerActive = { ...next, timer, proc };
    try {
      proc.stdin.write(JSON.stringify({ ...next.payload, workerReqId: next.id }) + "\n");
    } catch (err) {
      if (workerActive && workerActive.id === next.id) {
        workerActive = null;
        clearTimeout(timer);
        next.reject(err);
        pumpWorkerQueue();
      }
    }
  }

  function ensureWorker() {
    if (serverClosing) return null;
    if (workerProc) return workerProc;
    workerReady = false;
    workerBuf = "";
    const proc = spawn(pythonBin, [workerScript], { stdio: ["pipe", "pipe", "pipe"] });
    workerProc = proc;
    const startupTimer = setTimeout(() => {
      if (workerProc !== proc || workerReady) return;
      workerProc = null;
      try { proc.kill(); } catch {}
      while (workerQueue.length) {
        workerQueue.shift().reject(Object.assign(new Error("worker_startup_timeout"), { code: "TIMEOUT" }));
      }
    }, options.workerStartupTimeoutMs ?? 60000);
    startupTimer.unref();
    proc.once("close", () => clearTimeout(startupTimer));
    // Drain stderr so bursts never block the worker pipe
    proc.stderr.resume();
    proc.stdin.on("error", () => {});
    proc.on("error", (err) => {
      if (workerProc !== proc) return;
      workerProc = null;
      workerReady = false;
      if (workerActive && workerActive.proc === proc) {
        const active = workerActive;
        workerActive = null;
        clearTimeout(active.timer);
        active.reject(err);
      }
      pumpWorkerQueue();
    });
    proc.stdout.on("data", (chunk) => {
      if (workerProc !== proc) return;
      workerBuf += chunk.toString("utf-8");
      let nl;
      while ((nl = workerBuf.indexOf("\n")) >= 0) {
        const line = workerBuf.slice(0, nl).trim();
        workerBuf = workerBuf.slice(nl + 1);
        if (!line) continue;
        try {
          const msg = JSON.parse(line);
          if (!workerReady && msg.ready) {
            clearTimeout(startupTimer);
            workerReady = true;
            pumpWorkerQueue();
            continue;
          }
          if (!workerActive || workerActive.proc !== proc || msg.workerReqId !== workerActive.id) {
            continue;
          }
          const active = workerActive;
          workerActive = null;
          clearTimeout(active.timer);
          if (msg.error) active.reject(new Error(msg.error));
          else active.resolve(msg);
          pumpWorkerQueue();
        } catch {
          // ignore malformed line
        }
      }
    });
    proc.on("exit", () => {
      if (workerProc !== proc) return;
      workerProc = null;
      workerReady = false;
      if (workerActive && workerActive.proc === proc) {
        const active = workerActive;
        workerActive = null;
        clearTimeout(active.timer);
        active.reject(new Error("worker_exited"));
      }
      pumpWorkerQueue();
    });
    return proc;
  }

  if (usePersistentWorker && workerTimeoutMs >= 500) {
    ensureWorker();
  }

  function runMatcher(imagePath, lat, lon, accuracyM, gpsFilter = true, debug = false, minRadiusM = 100, adaptiveRadius = true) {
    if (usePersistentWorker && workerTimeoutMs >= 500) {
      return new Promise((resolve, reject) => {
        workerQueue.push({
          id: crypto.randomUUID(),
          resolve,
          reject,
          payload: {
            cmd: "localize",
            image: imagePath,
            manifest: manifestPath,
            cache: cachePath,
            lat,
            lon,
            accuracyM,
            gpsFilter,
            debug,
            minRadiusM,
            adaptiveRadius,
          },
        });
        pumpWorkerQueue();
      });
    }
    return new Promise((resolve, reject) => {
      const args = [
        matcherScript,
        "--image", imagePath,
        "--manifest", manifestPath,
        "--cache", cachePath,
        "--min-radius", String(minRadiusM),
      ];
      if (lat !== null && lon !== null) {
        args.push("--lat", String(lat), "--lon", String(lon));
        if (accuracyM !== null) args.push("--accuracy", String(accuracyM));
      }
      if (!gpsFilter) args.push("--no-gps-filter");
      if (!adaptiveRadius) args.push("--no-adaptive-radius");
      if (debug) args.push("--debug");
      execFile(pythonBin, args, { timeout: workerTimeoutMs }, (err, stdout, stderr) => {
        if (err) {
          if (err.killed || err.signal === "SIGTERM") {
            return reject(Object.assign(new Error("timeout"), { code: "TIMEOUT" }));
          }
          return reject(new Error(stderr || err.message));
        }
        try {
          resolve(JSON.parse(stdout.trim()));
        } catch (parseErr) {
          reject(parseErr);
        }
      });
    });
  }

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url ?? "/", `http://${req.headers.host ?? "localhost"}`);
    const pathname = url.pathname;

    if (await handleAdmin(req, res, url)) return;

    if (req.method === "GET" && pathname === "/health") {
      return sendJson(res, 200, {
        status: "ok",
        timestamp: new Date().toISOString(),
        landmarks: landmarks.length,
        datasetReady: landmarks.length > 0,
        workerReady: usePersistentWorker ? workerReady : null,
      });
    }

    if (req.method === "POST" && pathname === "/v1/localize") {
      let requestId = "";
      let tempFile = null;
      try {
        const webReq = new Request(url.toString(), {
          method: "POST",
          headers: req.headers,
          body: Readable.toWeb(req),
          duplex: "half",
        });
        const form = await webReq.formData();
        requestId = String(form.get("requestId") ?? "").trim();
        const file = form.get("image");
        if (!requestId || !file || typeof file.arrayBuffer !== "function") {
          console.error(`[localize] 400 invalid_input: missing requestId or image (requestId=${requestId})`);
          return sendJson(res, 400, { requestId, status: "invalid_input", reason: "missing_request_id_or_image" });
        }

        const buf = Buffer.from(await file.arrayBuffer());
        if (buf.length === 0 || buf.length > MAX_IMAGE_BYTES) {
          console.error(`[localize] 400 invalid_input: image size ${buf.length} (limit ${MAX_IMAGE_BYTES})`);
          return sendJson(res, 400, { requestId, status: "invalid_input", reason: "image_size_out_of_bounds" });
        }

        // Verify JPEG magic bytes (FF D8 FF)
        if (buf.length < 3 || buf[0] !== 0xff || buf[1] !== 0xd8 || buf[2] !== 0xff) {
          console.error(`[localize] 400 invalid_input: invalid JPEG magic bytes`);
          return sendJson(res, 400, { requestId, status: "invalid_input", reason: "invalid_jpeg_magic" });
        }

        let lat = null;
        let lon = null;
        let accuracyM = null;
        const rawLat = form.get("lat");
        const rawLon = form.get("lon");
        const rawAcc = form.get("accuracyM");
        if (rawLat !== null || rawLon !== null) {
          lat = Number(rawLat);
          lon = Number(rawLon);
          if (!isValidCoord(lat, lon)) {
            console.error(`[localize] 400 invalid_input: invalid coord lat=${rawLat} lon=${rawLon}`);
            return sendJson(res, 400, { requestId, status: "invalid_input", reason: "invalid_coord" });
          }
        }
        if (rawAcc !== null) {
          accuracyM = Number(rawAcc);
          if (!Number.isFinite(accuracyM) || accuracyM < 0) {
            console.error(`[localize] 400 invalid_input: invalid accuracyM=${rawAcc}`);
            return sendJson(res, 400, { requestId, status: "invalid_input", reason: "invalid_accuracy" });
          }
        }

        tempFile = path.join(os.tmpdir(), `hvps-${crypto.randomUUID()}.jpg`);
        await fsp.writeFile(tempFile, buf);

        if (landmarks.length === 0) {
          return sendJson(res, 200, {
            requestId,
            status: "no_match",
            decisionState: "INSUFFICIENT_REFERENCE_DATA",
            gpsConflict: false,
            searchRadiusM: 0,
            candidateCount: 0,
            algorithmsExecuted: [],
            modelAvailability: { sift: true, xfeat: false, mixvpr: false },
            latencyMs: 0,
            rejectionReason: "insufficient_reference_data",
          });
        }

        const rawGpsFilter = String(form.get("gpsFilter") ?? "true").trim().toLowerCase();
        const gpsFilter = !["false", "0", "off", "no"].includes(rawGpsFilter);
        const rawAdaptive = String(form.get("adaptiveRadius") ?? "true").trim().toLowerCase();
        const adaptiveRadius = !["false", "0", "off", "no"].includes(rawAdaptive);
        const minRadiusM = Number(form.get("minRadiusM") ?? 100);
        if (!Number.isFinite(minRadiusM) || minRadiusM < 10 || minRadiusM > 5000) {
          return sendJson(res, 400, { requestId, status: "invalid_input", reason: "invalid_search_radius" });
        }
        const debug = String(form.get("debug") ?? "false").trim().toLowerCase() === "true";

        if (activeLocalize >= maxConcurrentLocalize) {
          return sendJson(res, 503, { requestId, status: "busy" });
        }
        activeLocalize += 1;
        const t0 = Date.now();
        try {
          const result = await runMatcher(tempFile, lat, lon, accuracyM, gpsFilter, debug, minRadiusM, adaptiveRadius);
          const latencyMs = Date.now() - t0;
          if (result.status === "ok") {
            return sendJson(res, 200, { requestId, latencyMs, ...result });
          }
          if (result.status === "invalid_input") {
            console.error(`[localize] 400 invalid_input: matcher returned invalid_input (${result.error ?? "unknown"})`);
            return sendJson(res, 400, { requestId, status: "invalid_input", reason: result.error || "matcher_invalid_input" });
          }
          return sendJson(res, 200, { requestId, latencyMs, ...result });
        } finally {
          activeLocalize -= 1;
        }
      } catch (err) {
        if (err?.code === "TIMEOUT") {
          return sendJson(res, 504, { requestId, status: "timeout" });
        }
        console.error(`[localize] 400 invalid_input: exception ${err?.message || err}`);
        return sendJson(res, 400, { requestId, status: "invalid_input", reason: `exception:${err?.message || "unknown"}` });
      } finally {
        if (tempFile) {
          await fsp.unlink(tempFile).catch(() => {});
        }
      }
    }

    if (req.method === "GET" && pathname === "/v1/address") {
      const lat = Number(url.searchParams.get("lat"));
      const lon = Number(url.searchParams.get("lon"));
      if (!url.searchParams.has("lat") || !url.searchParams.has("lon") || !isValidCoord(lat, lon)) {
        return sendJson(res, 400, { status: "invalid_input" });
      }
      let best = null;
      let bestDist = Infinity;
      for (const lm of landmarks) {
        const dist = haversineM(lat, lon, Number(lm.lat), Number(lm.lon));
        const radius = Math.max(Number(lm.uncertaintyM ?? 15), 30);
        if (dist <= radius && dist < bestDist) {
          bestDist = dist;
          best = lm;
        }
      }
      if (!best) {
        return sendJson(res, 200, { status: "unknown" });
      }
      return sendJson(res, 200, {
        status: "ok",
        label: String(best.label ?? best.id),
        landmarkId: String(best.id),
        approximate: true,
      });
    }

    if (req.method === "GET" && pathname === "/v1/offline-package") {
      const west = Number(url.searchParams.get("west") ?? -180);
      const south = Number(url.searchParams.get("south") ?? -90);
      const east = Number(url.searchParams.get("east") ?? 180);
      const north = Number(url.searchParams.get("north") ?? 90);
      if (![west, south, east, north].every(Number.isFinite)) {
        return sendJson(res, 400, { status: "invalid_input" });
      }
      const datasetDir = path.dirname(manifestPath);
      const selected = landmarks.filter((lm) => {
        const la = Number(lm.lat), lo = Number(lm.lon);
        return la >= south && la <= north && lo >= west && lo <= east;
      }).map((lm) => ({
        id: lm.id,
        label: lm.label ?? lm.id,
        lat: lm.lat,
        lon: lm.lon,
        cameraLat: lm.cameraLat ?? null,
        cameraLon: lm.cameraLon ?? null,
        uncertaintyM: lm.uncertaintyM ?? 15,
        referenceImages: lm.referenceImages ?? [],
        referenceHashes: lm.referenceHashes ?? [],
      }));
      return sendJson(res, 200, {
        version: "1.0",
        supported: false,
        status: "metadata_only",
        generatedAt: new Date().toISOString(),
        bounds: { west, south, east, north },
        descriptorFormat: "orb_hamming_256",
        landmarks: selected,
      });
    }

    if (req.method === "POST" && pathname === "/v1/shares") {
      const id = crypto.randomUUID();
      const writeToken = crypto.randomBytes(24).toString("hex");
      const viewerToken = crypto.randomBytes(16).toString("hex");
      const expiresAtMs = Date.now() + shareTtlMs;
      const expiresAt = new Date(expiresAtMs).toISOString();
      const origin = publicOrigin || `http://${req.headers.host ?? "localhost:8080"}`;
      const viewerUrl = `${origin}/v1/view/${viewerToken}`;
      shares.set(id, {
        id,
        writeToken,
        viewerToken,
        expiresAt,
        expiresAtMs,
        revoked: false,
        position: null,
      });
      return sendJson(res, 201, { id, writeToken, viewerToken, viewerUrl, expiresAt });
    }

    const posMatch = pathname.match(/^\/v1\/shares\/([^/]+)\/position$/);
    if (req.method === "PUT" && posMatch) {
      const share = getActiveShareById(posMatch[1]);
      if (!share) {
        res.writeHead(404);
        return res.end();
      }
      const auth = req.headers.authorization ?? "";
      if (auth !== `Bearer ${share.writeToken}`) {
        res.writeHead(401);
        return res.end();
      }
      try {
        const body = await readJsonBody(req);
        const { lat, lon, accuracyMeters, source, timestamp } = body;
        if (
          !isValidCoord(Number(lat), Number(lon)) ||
          (accuracyMeters !== null && (!Number.isFinite(Number(accuracyMeters)) || Number(accuracyMeters) < 0)) ||
          !VALID_SOURCES.has(source) ||
          typeof timestamp !== "string" ||
          !timestamp
        ) {
          return sendJson(res, 400, { status: "invalid_input" });
        }
        const parsedTs = Date.parse(timestamp);
        if (Number.isNaN(parsedTs)) {
          return sendJson(res, 400, { status: "invalid_input" });
        }
        share.position = {
          lat: Number(lat),
          lon: Number(lon),
          accuracyMeters: accuracyMeters === null ? null : Number(accuracyMeters),
          source,
          timestamp: new Date(parsedTs).toISOString(),
        };
        res.writeHead(204);
        return res.end();
      } catch {
        return sendJson(res, 400, { status: "invalid_input" });
      }
    }

    const delMatch = pathname.match(/^\/v1\/shares\/([^/]+)$/);
    if (req.method === "DELETE" && delMatch) {
      const share = getActiveShareById(delMatch[1]);
      if (!share) {
        res.writeHead(404);
        return res.end();
      }
      const auth = req.headers.authorization ?? "";
      if (auth !== `Bearer ${share.writeToken}`) {
        res.writeHead(401);
        return res.end();
      }
      share.revoked = true;
      res.writeHead(204);
      return res.end();
    }

    const viewMatch = pathname.match(/^\/v1\/view\/([^/]+)$/);
    if (req.method === "GET" && viewMatch) {
      const share = getActiveShareByViewer(viewMatch[1]);
      if (!share) {
        res.writeHead(404);
        return res.end();
      }
      const format = url.searchParams.get("format");
      const accept = req.headers.accept ?? "";
      if (format !== "json" && accept.includes("text/html")) {
        return sendHtml(res, 200, renderViewerHtml(share.viewerToken));
      }
      return sendJson(res, 200, {
        position: share.position,
        expiresAt: share.expiresAt,
      });
    }

    res.writeHead(404);
    res.end();
  });

  server.on("close", () => {
    serverClosing = true;
    while (workerQueue.length > 0) {
      const item = workerQueue.shift();
      item.reject(new Error("server_closed"));
    }
    if (workerProc) {
      const proc = workerProc;
      workerProc = null;
      try { proc.kill(); } catch {}
    }
  });

  return server;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const port = Number(process.env.PORT ?? 8080);
  const host = process.env.HOST ?? "0.0.0.0";
  const server = createServer();
  server.listen(port, host, () => {
    console.log(`HVPS backend listening on http://${host}:${port}`);
  });
}
