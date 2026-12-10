import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import fsp from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { Readable } from "node:stream";

export function isLoopback(remoteAddress) {
  return (
    remoteAddress === "127.0.0.1" ||
    remoteAddress === "::1" ||
    remoteAddress === "::ffff:127.0.0.1"
  );
}

export function isAdminAuthorized(req, adminToken) {
  if (adminToken) {
    return req.headers.authorization === `Bearer ${adminToken}`;
  }
  return isLoopback(req.socket?.remoteAddress);
}

function sendJson(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Content-Length": Buffer.byteLength(body),
  });
  res.end(body);
}

export function renderAdminHtml() {
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>HVPS Dataset Admin</title>
  <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
  <style>
    body { font-family: system-ui, sans-serif; max-width: 960px; margin: 1.5rem auto; padding: 0 1rem; color: #111; }
    .grid { display: grid; grid-template-columns: 1fr 1fr; gap: 1rem; }
    .card { border: 1px solid #ddd; border-radius: 8px; padding: 1rem; background: #fafafa; }
    label { display: block; font-size: 0.85rem; margin-top: 0.5rem; font-weight: 600; }
    input, button { width: 100%; padding: 0.45rem; margin-top: 0.2rem; box-sizing: border-box; }
    button { cursor: pointer; background: #111; color: #fff; border: 0; border-radius: 4px; margin-top: 0.75rem; }
    button.secondary { background: #555; }
    button.danger { background: #b91c1c; }
    #map { height: 320px; border-radius: 6px; border: 1px solid #ccc; }
    table { width: 100%; border-collapse: collapse; margin-top: 1rem; font-size: 0.9rem; }
    th, td { border-bottom: 1px solid #ddd; padding: 0.5rem; text-align: left; }
    img.thumb { max-width: 90px; max-height: 60px; border-radius: 4px; }
    @media (max-width: 720px) { .grid { grid-template-columns: 1fr; } }
  </style>
</head>
<body>
  <h2>HVPS Reference Dataset Admin</h2>
  <div class="grid">
    <div class="card">
      <h3>Add / Update Landmark</h3>
      <form id="lmForm">
        <label>Landmark ID <input name="id" required placeholder="L01"></label>
        <label>Name / Address Label <input name="label" required placeholder="North Gate Arch"></label>
        <label>Latitude <input name="lat" id="latInput" type="number" step="any" required></label>
        <label>Longitude <input name="lon" id="lonInput" type="number" step="any" required></label>
        <label>Uncertainty (m) <input name="uncertaintyM" type="number" step="any" value="15" required></label>
        <label>Reference JPEG <input name="image" id="imgInput" type="file" accept="image/jpeg" required></label>
        <img id="preview" class="thumb" style="display:none;margin-top:0.5rem;" alt="preview">
        <button type="submit">Save &amp; Build Descriptors</button>
      </form>
      <div id="msg" style="margin-top:0.5rem;font-size:0.9rem;"></div>
    </div>
    <div class="card">
      <h3>OpenStreetMap Coordinate Picker</h3>
      <div id="map"></div>
      <p style="font-size:0.85rem;color:#555;">Click map to set latitude &amp; longitude.</p>
      <button class="secondary" onclick="exportDataset()">Export Manifest JSON</button>
    </div>
  </div>
  <div class="card" style="margin-top:1rem;">
    <h3>Landmarks</h3>
    <table>
      <thead><tr><th>ID</th><th>Label</th><th>Coords</th><th>Uncertainty</th><th>Preview</th><th>Actions</th></tr></thead>
      <tbody id="rows"></tbody>
    </table>
  </div>
  <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
  <script>
    const latInput = document.getElementById("latInput");
    const lonInput = document.getElementById("lonInput");
    const imgInput = document.getElementById("imgInput");
    const preview = document.getElementById("preview");
    const msg = document.getElementById("msg");

    if (window.L) {
      const map = L.map("map").setView([23.7305, 90.4205], 16);
      L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
        attribution: "&copy; OpenStreetMap contributors"
      }).addTo(map);
      let marker = null;
      map.on("click", (e) => {
        latInput.value = e.latlng.lat.toFixed(6);
        lonInput.value = e.latlng.lng.toFixed(6);
        if (marker) marker.setLatLng(e.latlng);
        else marker = L.marker(e.latlng).addTo(map);
      });
    } else {
      document.getElementById("map").textContent = "Map unavailable offline; enter coordinates manually.";
    }

    imgInput.addEventListener("change", () => {
      const file = imgInput.files[0];
      if (!file) return;
      preview.src = URL.createObjectURL(file);
      preview.style.display = "block";
    });

    async function loadLandmarks() {
      const res = await fetch("/admin/api/landmarks");
      const data = await res.json();
      lastCompareData = data;
      const tbody = document.getElementById("rows");
      tbody.innerHTML = "";
      for (const lm of data.landmarks) {
        const tr = document.createElement("tr");
        const refs = lm.referenceImages || [];
        const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
        const thumbs = refs.map((imgFile, idx) =>
          "<div style='display:inline-block;margin:2px;text-align:center;'>" +
          "<img class='thumb' src='/admin/api/images/" + encodeURIComponent(imgFile) + "'><br>" +
          "<button class='danger' style='padding:2px 6px;font-size:0.75rem;' onclick='delRef(" + JSON.stringify(lm.id) + "," + idx + ")'>Remove #" + idx + "</button>" +
          "</div>"
        ).join("");
        tr.innerHTML =
          "<td>" + esc(lm.id) + "</td>" +
          "<td>" + esc(lm.label) + "</td>" +
          "<td>" + lm.lat.toFixed(6) + ", " + lm.lon.toFixed(6) + "</td>" +
          "<td>" + lm.uncertaintyM + " m</td>" +
          "<td>" + thumbs + "</td>" +
          "<td><button class='danger' onclick='delLm(" + JSON.stringify(lm.id) + ")'>Delete</button></td>";
        tbody.appendChild(tr);
      }
    }

    document.getElementById("lmForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      msg.textContent = "Saving and indexing…";
      const form = new FormData(e.target);
      const res = await fetch("/admin/api/landmarks", { method: "POST", body: form });
      const data = await res.json();
      lastCompareData = data;
      msg.textContent = res.ok ? "Saved " + data.landmark.id : ("Error: " + (data.error || res.status));
      if (res.ok) loadLandmarks();
    });

    async function delLm(id) {
      await fetch("/admin/api/landmarks/" + encodeURIComponent(id), { method: "DELETE" });
      loadLandmarks();
    }

    async function delRef(id, idx) {
      await fetch("/admin/api/landmarks/" + encodeURIComponent(id) + "/references/" + idx, { method: "DELETE" });
      loadLandmarks();
    }

    function exportDataset() {
      window.location.href = "/admin/api/export";
    }

    loadLandmarks();
  </script>
</body>
</html>`;
}

export function renderQaHtml() {
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>HVPS Manual QA</title>
  <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
  <style>
    body { font-family: system-ui, sans-serif; max-width: 780px; margin: 1.5rem auto; padding: 0 1rem; color: #111; }
    .card { border: 1px solid #ddd; border-radius: 8px; padding: 1rem; background: #fafafa; margin-bottom: 1rem; }
    label { display: block; font-size: 0.85rem; margin-top: 0.5rem; font-weight: 600; }
    input, button { width: 100%; padding: 0.45rem; margin-top: 0.2rem; box-sizing: border-box; }
    button { cursor: pointer; background: #111; color: #fff; border: 0; border-radius: 4px; margin-top: 0.75rem; }
    pre { background: #111; color: #0f0; padding: 0.75rem; border-radius: 6px; overflow-x: auto; font-size: 0.85rem; }
  </style>
</head>
<body>
  <h2>HVPS Manual QA — Localization Tester</h2>
  <div class="card">
    <form id="qaForm">
      <label>Request ID <input name="requestId" value="qa-1" required></label>
      <label>Query JPEG (max 2 MB) <input name="image" type="file" accept="image/jpeg" required></label>
      <label>Latitude (optional) <input name="lat" type="number" step="any" placeholder="23.7301"></label>
      <label>Longitude (optional) <input name="lon" type="number" step="any" placeholder="90.4201"></label>
      <label>Accuracy (m, optional) <input name="accuracyM" type="number" step="any" placeholder="15"></label>
      <label style="display:flex;align-items:center;gap:0.5rem;"><input name="gpsFilter" type="checkbox" checked style="width:auto;"> Enable GPS-assisted candidate filtering</label>
      <label>Min Radius (m) <input name="minRadiusM" type="number" step="any" value="100"></label>
      <label style="display:flex;align-items:center;gap:0.5rem;"><input name="adaptiveRadius" type="checkbox" checked style="width:auto;"> Adaptive radius: max(minRadius, 2 &times; accuracy)</label>
      <button type="submit">Run POST /v1/localize</button>
      <button type="button" id="compareBtn" style="background:#1d4ed8;">Compare 4 Methods (ORB / SIFT+BF / AKAZE / SIFT+FLANN)</button>
      <button type="button" id="exportQaBtn" class="secondary" style="background:#555;">Export Benchmark JSON</button>
    </form>
  </div>
  <div id="compareOut" style="margin-bottom:1rem;"></div>
  <div class="card">
    <div><strong>HTTP Status:</strong> <span id="httpStatus">—</span> | <strong>Latency:</strong> <span id="latency">—</span></div>
    <div id="metrics" style="margin:0.5rem 0;font-size:0.9rem;"></div>
    <div id="gpsMeta" style="margin:0.5rem 0;font-size:0.85rem;color:#333;"></div>
    <div id="qaMap" style="height:240px;border-radius:6px;border:1px solid #ccc;margin:0.5rem 0;display:none;"></div>
    <img id="matchVis" style="display:none;max-width:100%;border-radius:6px;margin:0.5rem 0;border:1px solid #ccc;" alt="Side-by-side feature matches">
    <pre id="rawOut">Submit a query image to inspect the raw JSON response.</pre>
  </div>
  <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
  <script>
    let qaMap = null, qaLayer = null, lastLocalizeData = null, lastLocalizeStatus = null;
    async function toJpegBlob(file) {
      if (file.type === "image/jpeg" && file.size <= 2 * 1024 * 1024) return file;
      const bmp = await createImageBitmap(file);
      const scale = Math.min(1, 1600 / Math.max(bmp.width, bmp.height));
      const c = document.createElement("canvas");
      c.width = Math.round(bmp.width * scale);
      c.height = Math.round(bmp.height * scale);
      c.getContext("2d").drawImage(bmp, 0, 0, c.width, c.height);
      return new Promise((res) => c.toBlob((b) => res(b), "image/jpeg", 0.88));
    }
    document.getElementById("qaForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const form = new FormData();
      const f = e.target;
      form.set("requestId", f.requestId.value);
      if (f.image.files[0]) form.set("image", f.image.files[0]);
      if (f.lat.value !== "") form.set("lat", f.lat.value);
      if (f.lon.value !== "") form.set("lon", f.lon.value);
      if (f.accuracyM.value !== "") form.set("accuracyM", f.accuracyM.value);
      form.set("gpsFilter", f.gpsFilter.checked ? "true" : "false");
      form.set("minRadiusM", f.minRadiusM.value || "100");
      form.set("adaptiveRadius", f.adaptiveRadius.checked ? "true" : "false");
      form.set("debug", "true");

      const t0 = performance.now();
      const res = await fetch("/v1/localize", { method: "POST", body: form });
      const ms = (performance.now() - t0).toFixed(1);
      const data = await res.json();
      lastCompareData = data;
      document.getElementById("httpStatus").textContent = res.status;
      document.getElementById("latency").textContent = ms + " ms";

      const d = data.diagnostics || {};
      document.getElementById("metrics").innerHTML =
        "<strong>Detected Landmark:</strong> " + (data.landmarkId || "none") +
        " | <strong>Confidence:</strong> " + (d.confidence ?? "—") +
        " | <strong>ORB Keypoints:</strong> " + (d.queryKeypoints ?? "—") +
        " | <strong>Good Matches:</strong> " + (d.goodMatches ?? "—") +
        " | <strong>RANSAC Inliers:</strong> " + (d.inliers ?? data.inliers ?? "—") +
        " | <strong>Inlier Ratio:</strong> " + (d.inlierRatio ?? "—");

      const exp = (d.expansionHistory || []).map((x) => x.radiusM + "m(" + x.candidates + ")").join(" -> ");
      document.getElementById("gpsMeta").innerHTML =
        "<strong>Decision:</strong> " + (d.decisionState ?? "—") +
        " | <strong>Calc Radius:</strong> " + (d.calculatedRadiusM ?? "—") + " m" +
        " | <strong>Candidates (Filtered/Total):</strong> " + (d.candidateCount ?? "—") + "/" + (d.totalCandidates ?? "—") +
        " | <strong>Expansion:</strong> " + (exp || "none");

      const qLat = parseFloat(f.lat.value), qLon = parseFloat(f.lon.value);
      const mapEl = document.getElementById("qaMap");
      if (window.L && Number.isFinite(qLat) && Number.isFinite(qLon)) {
        mapEl.style.display = "block";
        if (!qaMap) {
          qaMap = L.map("qaMap").setView([qLat, qLon], 16);
          L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", { attribution: "&copy; OSM" }).addTo(qaMap);
          qaLayer = L.layerGroup().addTo(qaMap);
        }
        qaLayer.clearLayers();
        qaMap.setView([qLat, qLon], 16);
        L.marker([qLat, qLon]).addTo(qaLayer).bindPopup("Query GPS");
        if (d.calculatedRadiusM > 0) L.circle([qLat, qLon], { radius: d.calculatedRadiusM, color: "#2563eb" }).addTo(qaLayer);
        if (data.lat && data.lon) L.circleMarker([data.lat, data.lon], { radius: 7, color: "#16a34a" }).addTo(qaLayer).bindPopup(data.landmarkId || "Matched");
      } else {
        mapEl.style.display = "none";
      }

      const vis = document.getElementById("matchVis");
      if (d.matchVisBase64) {
        vis.src = "data:image/jpeg;base64," + d.matchVisBase64;
        vis.style.display = "block";
      } else {
        vis.style.display = "none";
      }

      const rawCopy = { ...data };
      if (rawCopy.diagnostics && rawCopy.diagnostics.matchVisBase64) {
        rawCopy.diagnostics = { ...rawCopy.diagnostics, matchVisBase64: "<omitted>" };
      }
      document.getElementById("rawOut").textContent = JSON.stringify(rawCopy, null, 2);
    });

    let lastCompareData = null;
    document.getElementById("exportQaBtn").addEventListener("click", () => {
      if (!lastCompareData && !lastLocalizeData) { alert("Run a localization or comparison first."); return; }
      const payload = { localizeHttpStatus: lastLocalizeStatus, localizeResponse: lastLocalizeData, benchmarkComparison: lastCompareData, exportedAt: new Date().toISOString() };
      const blob = new Blob([JSON.stringify(payload, null, 2)], { type: "application/json" });
      const a = document.createElement("a");
      a.href = URL.createObjectURL(blob);
      a.download = "hvps-benchmark-" + Date.now() + ".json";
      a.click();
    });

    document.getElementById("compareBtn").addEventListener("click", async () => {
      const f = document.getElementById("qaForm");
      if (!f.image.files[0]) { alert("Select a query JPEG first."); return; }
      const out = document.getElementById("compareOut");
      out.innerHTML = "<div class='card'>Running 4-method comparison &amp; production /v1/localize…</div>";
      const jpegBlob = await toJpegBlob(f.image.files[0]);
      const form = new FormData();
      form.set("image", jpegBlob, "query.jpg");

      const locForm = new FormData();
      locForm.set("requestId", f.requestId.value || "qa-compare");
      locForm.set("image", jpegBlob, "query.jpg");
      if (f.lat.value !== "") locForm.set("lat", f.lat.value);
      if (f.lon.value !== "") locForm.set("lon", f.lon.value);
      if (f.accuracyM.value !== "") locForm.set("accuracyM", f.accuracyM.value);
      locForm.set("gpsFilter", f.gpsFilter.checked ? "true" : "false");
      locForm.set("minRadiusM", f.minRadiusM.value || "100");
      locForm.set("adaptiveRadius", f.adaptiveRadius.checked ? "true" : "false");
      locForm.set("debug", "true");

      const [res, locRes] = await Promise.all([
        fetch("/qa/compare", { method: "POST", body: form }),
        fetch("/v1/localize", { method: "POST", body: locForm }),
      ]);
      const data = await res.json();
      lastCompareData = data;
      lastLocalizeStatus = locRes.status;
      lastLocalizeData = await locRes.json();
      if (!res.ok || data.error) {
        out.innerHTML = "<div class='card'>Error: " + (data.error || res.status) + "</div>";
        return;
      }
      out.innerHTML = data.results.map((r) => {
        const hStr = r.homography ? r.homography.map((row) => row.join(", ")).join("\\n") : "null";
        return "<div class='card'>" +
          "<h3>" + r.method + " (" + r.landmarkId + ")</h3>" +
          "<div><strong>Keypoints (Ref/Query):</strong> " + r.refKeypoints + " / " + r.queryKeypoints +
          " | <strong>Good Matches:</strong> " + r.goodMatches +
          " | <strong>RANSAC Inliers:</strong> " + r.ransacInliers +
          " | <strong>Inlier Ratio:</strong> " + r.inlierRatio +
          " | <strong>Latency:</strong> " + r.latencyMs + " ms</div>" +
          "<div><strong>Boundary Valid:</strong> " + (r.homographyValidation?.boundaryValid ?? false) +
          " | <strong>Reproj Err:</strong> " + (r.homographyValidation?.meanReprojErrorPx ?? "—") + " px" +
          " | <strong>Coverage (Q/R):</strong> " + (r.homographyValidation?.spatialCoverage ?? "—") + " / " + (r.homographyValidation?.refSpatialCoverage ?? "—") +
          " | <strong>Status/Rejection:</strong> " + r.rejectionReason + "</div>" +
          (r.matchVisBase64 ? "<img style='max-width:100%;margin-top:0.5rem;border-radius:4px;' src='data:image/jpeg;base64," + r.matchVisBase64 + "'>" : "") +
          "<pre style='margin-top:0.5rem;'>H:\\n" + hStr + "</pre>" +
          "</div>";
      }).join("");
    });
  </script>
</body>
</html>`;
}

export function createAdminHandler({
  manifestPath,
  cachePath,
  pythonBin,
  importerScript,
  adminToken,
  getLandmarks,
  setLandmarks,
}) {
  const datasetDir = path.dirname(manifestPath);
  const refsDir = path.join(datasetDir, "references");

  function rebuildCache() {
    return new Promise((resolve, reject) => {
      execFile(
        pythonBin,
        [importerScript, "--manifest", manifestPath, "--cache", cachePath],
        { timeout: 30000 },
        (err, stdout, stderr) => {
          if (err) return reject(new Error(stderr || err.message));
          resolve(JSON.parse(stdout.trim() || "{}"));
        }
      );
    });
  }

  async function saveManifest(landmarks) {
    await fsp.mkdir(datasetDir, { recursive: true });
    await fsp.writeFile(manifestPath, JSON.stringify({ landmarks }, null, 2), "utf-8");
    setLandmarks(landmarks);
    return rebuildCache();
  }

  return async function handleAdmin(req, res, url) {
    const pathname = url.pathname;
    if (!pathname.startsWith("/admin") && pathname !== "/qa" && pathname !== "/qa/compare" && pathname !== "/demo") return false;

    if (!isAdminAuthorized(req, adminToken)) {
      res.writeHead(403);
      res.end("Forbidden: local admin access only");
      return true;
    }

    if (req.method === "GET" && pathname === "/demo") {
      const lms = getLandmarks();
      const html = `<!doctype html><html><head><meta charset="utf-8"><title>HVPS Demo Dashboard</title>
      <style>body{font-family:system-ui,sans-serif;max-width:860px;margin:1.5rem auto;padding:0 1rem;}
      .card{border:1px solid #ddd;border-radius:8px;padding:1rem;margin-bottom:1rem;background:#fafafa;}</style></head>
      <body><h2>HVPS Competition Demo Dashboard</h2>
      <div class="card"><strong>Reference Landmarks Loaded:</strong> ${lms.length} |
      <a href="/admin">Dataset Admin</a> | <a href="/qa">Manual QA &amp; 4-Method Benchmark</a></div>
      <div class="card"><h3>Registered Landmarks</h3><ul>${lms.map((l) => `<li><strong>${l.id}</strong> — ${l.label} (${l.lat}, ${l.lon}, ±${l.uncertaintyM}m, refs: ${(l.referenceImages || []).length})</li>`).join("") || "<li>No landmarks uploaded yet.</li>"}</ul></div>
      </body></html>`;
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8", "Content-Length": Buffer.byteLength(html) });
      res.end(html);
      return true;
    }

    if (req.method === "GET" && pathname === "/qa") {
      const html = renderQaHtml();
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8", "Content-Length": Buffer.byteLength(html) });
      res.end(html);
      return true;
    }

    if (req.method === "POST" && pathname === "/qa/compare") {
      let tempFile = null;
      try {
        const webReq = new Request(url.toString(), {
          method: "POST",
          headers: req.headers,
          body: Readable.toWeb(req),
          duplex: "half",
        });
        const form = await webReq.formData();
        const file = form.get("image");
        if (!file || typeof file.arrayBuffer !== "function") {
          sendJson(res, 400, { error: "Missing image" });
          return true;
        }
        const buf = Buffer.from(await file.arrayBuffer());
        tempFile = path.join(os.tmpdir(), `hvps-cmp-${crypto.randomUUID()}.jpg`);
        await fsp.writeFile(tempFile, buf);
        const compareScript = path.join(path.dirname(importerScript), "compare_methods.py");
        const out = await new Promise((resolve, reject) => {
          execFile(
            pythonBin,
            [compareScript, "--image", tempFile, "--manifest", manifestPath],
            { timeout: 30000, maxBuffer: 16 * 1024 * 1024 },
            (err, stdout, stderr) => {
              if (err) return reject(new Error(stderr || err.message));
              resolve(JSON.parse(stdout.trim()));
            }
          );
        });
        sendJson(res, 200, out);
      } catch (err) {
        sendJson(res, 500, { error: err.message });
      } finally {
        if (tempFile) await fsp.unlink(tempFile).catch(() => {});
      }
      return true;
    }

    if (req.method === "GET" && pathname === "/admin") {
      const html = renderAdminHtml();
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8", "Content-Length": Buffer.byteLength(html) });
      res.end(html);
      return true;
    }

    if (req.method === "GET" && pathname === "/admin/api/landmarks") {
      sendJson(res, 200, { landmarks: getLandmarks() });
      return true;
    }

    if (req.method === "GET" && pathname === "/admin/api/export") {
      const body = JSON.stringify({ landmarks: getLandmarks() }, null, 2);
      res.writeHead(200, {
        "Content-Type": "application/json; charset=utf-8",
        "Content-Disposition": "attachment; filename=\"manifest.json\"",
        "Content-Length": Buffer.byteLength(body),
      });
      res.end(body);
      return true;
    }

    if (req.method === "POST" && pathname === "/admin/api/import") {
      const chunks = [];
      for await (const c of req) chunks.push(c);
      try {
        const parsed = JSON.parse(Buffer.concat(chunks).toString("utf-8"));
        const list = Array.isArray(parsed) ? parsed : parsed.landmarks;
        if (!Array.isArray(list)) {
          sendJson(res, 400, { error: "Invalid manifest format" });
          return true;
        }
        const rootResolved = path.resolve(datasetDir);
        for (const lm of list) {
          for (const rel of lm.referenceImages ?? []) {
            const full = path.resolve(datasetDir, String(rel));
            if (!full.startsWith(rootResolved + path.sep)) {
              sendJson(res, 400, { error: `Invalid reference path: ${rel}` });
              return true;
            }
          }
        }
        const summary = await saveManifest(list);
        sendJson(res, 200, { status: "ok", ...summary });
      } catch (err) {
        sendJson(res, 400, { error: err.message });
      }
      return true;
    }

    if (req.method === "POST" && pathname === "/admin/api/landmarks") {
      try {
        const webReq = new Request(url.toString(), {
          method: "POST",
          headers: req.headers,
          body: Readable.toWeb(req),
          duplex: "half",
        });
        const form = await webReq.formData();
        const id = String(form.get("id") ?? "").trim();
        const label = String(form.get("label") ?? id).trim();
        const lat = Number(form.get("lat"));
        const lon = Number(form.get("lon"));
        const uncertaintyM = Number(form.get("uncertaintyM") ?? 15);
        const file = form.get("image");
        if (!id || !Number.isFinite(lat) || !Number.isFinite(lon) || !file || typeof file.arrayBuffer !== "function") {
          sendJson(res, 400, { error: "Missing required fields" });
          return true;
        }

        const buf = Buffer.from(await file.arrayBuffer());
        const sha256 = crypto.createHash("sha256").update(buf).digest("hex");
        const landmarks = [...getLandmarks()];
        const dup = landmarks.find((l) => l.imageSha256 === sha256 && l.id !== id);
        if (dup) {
          sendJson(res, 409, { error: `Duplicate image matches ${dup.id}` });
          return true;
        }

        await fsp.mkdir(refsDir, { recursive: true });
        const safeId = id.replace(/[^a-zA-Z0-9_-]/g, "_");
        const existingIdx = landmarks.findIndex((l) => l.id === id);
        const existing = existingIdx >= 0 ? landmarks[existingIdx] : null;
        const refIdx = existing ? (existing.referenceImages?.length ?? 0) : 0;
        const relPath = `references/${safeId}_${refIdx}.jpg`;
        await fsp.writeFile(path.join(datasetDir, relPath), buf);

        const refImages = existing ? [...(existing.referenceImages ?? []), relPath] : [relPath];
        const refHashes = existing ? [...(existing.referenceHashes ?? []), sha256] : [sha256];
        const entry = {
          ...(existing ?? {}),
          id,
          label,
          lat,
          lon,
          uncertaintyM,
          referenceImages: refImages,
          referenceHashes: refHashes,
          imageSha256: sha256,
        };
        if (existingIdx >= 0) landmarks[existingIdx] = entry;
        else landmarks.push(entry);

        const summary = await saveManifest(landmarks);
        sendJson(res, 201, { landmark: entry, ...summary });
      } catch (err) {
        sendJson(res, 400, { error: err.message });
      }
      return true;
    }

    const delRefMatch = pathname.match(/^\/admin\/api\/landmarks\/([^/]+)\/references\/(\d+)$/);
    if (req.method === "DELETE" && delRefMatch) {
      const id = decodeURIComponent(delRefMatch[1]);
      const refIdx = Number(delRefMatch[2]);
      const landmarks = [...getLandmarks()];
      const idx = landmarks.findIndex((l) => l.id === id);
      if (idx < 0 || !landmarks[idx].referenceImages || refIdx >= landmarks[idx].referenceImages.length) {
        res.writeHead(404);
        res.end();
        return true;
      }
      landmarks[idx] = {
        ...landmarks[idx],
        referenceImages: landmarks[idx].referenceImages.filter((_, i) => i !== refIdx),
        referenceHashes: (landmarks[idx].referenceHashes ?? []).filter((_, i) => i !== refIdx),
      };
      await saveManifest(landmarks);
      res.writeHead(204);
      res.end();
      return true;
    }

    const editMatch = pathname.match(/^\/admin\/api\/landmarks\/([^/]+)$/);
    if (req.method === "PUT" && editMatch) {
      const id = decodeURIComponent(editMatch[1]);
      const chunks = [];
      for await (const c of req) chunks.push(c);
      try {
        const patch = JSON.parse(Buffer.concat(chunks).toString("utf-8"));
        const landmarks = [...getLandmarks()];
        const idx = landmarks.findIndex((l) => l.id === id);
        if (idx < 0) {
          res.writeHead(404);
          res.end();
          return true;
        }
        landmarks[idx] = {
          ...landmarks[idx],
          ...(patch.label !== undefined ? { label: String(patch.label) } : {}),
          ...(patch.lat !== undefined ? { lat: Number(patch.lat) } : {}),
          ...(patch.lon !== undefined ? { lon: Number(patch.lon) } : {}),
          ...(patch.uncertaintyM !== undefined ? { uncertaintyM: Number(patch.uncertaintyM) } : {}),
        };
        await saveManifest(landmarks);
        sendJson(res, 200, { landmark: landmarks[idx] });
      } catch (err) {
        sendJson(res, 400, { error: err.message });
      }
      return true;
    }

    if (req.method === "DELETE" && editMatch) {
      const id = decodeURIComponent(editMatch[1]);
      const landmarks = getLandmarks().filter((l) => l.id !== id);
      await saveManifest(landmarks);
      res.writeHead(204);
      res.end();
      return true;
    }

    if (req.method === "GET" && pathname.startsWith("/admin/api/images/")) {
      const rel = decodeURIComponent(pathname.slice("/admin/api/images/".length));
      const full = path.resolve(datasetDir, rel);
      if (!full.startsWith(path.resolve(datasetDir)) || !fs.existsSync(full)) {
        res.writeHead(404);
        res.end();
        return true;
      }
      const data = await fsp.readFile(full);
      res.writeHead(200, { "Content-Type": "image/jpeg", "Content-Length": data.length });
      res.end(data);
      return true;
    }

    res.writeHead(404);
    res.end();
    return true;
  };
}
