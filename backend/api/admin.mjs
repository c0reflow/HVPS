import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import fsp from "node:fs/promises";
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
      const tbody = document.getElementById("rows");
      tbody.innerHTML = "";
      for (const lm of data.landmarks) {
        const tr = document.createElement("tr");
        const imgFile = (lm.referenceImages && lm.referenceImages[0]) || "";
        tr.innerHTML =
          "<td>" + lm.id + "</td>" +
          "<td>" + (lm.label || "") + "</td>" +
          "<td>" + lm.lat.toFixed(6) + ", " + lm.lon.toFixed(6) + "</td>" +
          "<td>" + lm.uncertaintyM + " m</td>" +
          "<td>" + (imgFile ? "<img class='thumb' src='/admin/api/images/" + encodeURIComponent(imgFile) + "'>" : "") + "</td>" +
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
      msg.textContent = res.ok ? "Saved " + data.landmark.id : ("Error: " + (data.error || res.status));
      if (res.ok) loadLandmarks();
    });

    async function delLm(id) {
      await fetch("/admin/api/landmarks/" + encodeURIComponent(id), { method: "DELETE" });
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
  <style>
    body { font-family: system-ui, sans-serif; max-width: 720px; margin: 1.5rem auto; padding: 0 1rem; color: #111; }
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
      <button type="submit">Run POST /v1/localize</button>
    </form>
  </div>
  <div class="card">
    <div><strong>HTTP Status:</strong> <span id="httpStatus">—</span> | <strong>Latency:</strong> <span id="latency">—</span></div>
    <pre id="rawOut">Submit a query image to inspect the raw JSON response.</pre>
  </div>
  <script>
    document.getElementById("qaForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const form = new FormData();
      const f = e.target;
      form.set("requestId", f.requestId.value);
      if (f.image.files[0]) form.set("image", f.image.files[0]);
      if (f.lat.value !== "") form.set("lat", f.lat.value);
      if (f.lon.value !== "") form.set("lon", f.lon.value);
      if (f.accuracyM.value !== "") form.set("accuracyM", f.accuracyM.value);

      const t0 = performance.now();
      const res = await fetch("/v1/localize", { method: "POST", body: form });
      const ms = (performance.now() - t0).toFixed(1);
      document.getElementById("httpStatus").textContent = res.status;
      document.getElementById("latency").textContent = ms + " ms";
      document.getElementById("rawOut").textContent = JSON.stringify(await res.json(), null, 2);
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
    if (!pathname.startsWith("/admin") && pathname !== "/qa") return false;

    if (!isAdminAuthorized(req, adminToken)) {
      res.writeHead(403);
      res.end("Forbidden: local admin access only");
      return true;
    }

    if (req.method === "GET" && pathname === "/qa") {
      const html = renderQaHtml();
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8", "Content-Length": Buffer.byteLength(html) });
      res.end(html);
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
        const relPath = `references/${id.replace(/[^a-zA-Z0-9_-]/g, "_")}.jpg`;
        await fsp.writeFile(path.join(datasetDir, relPath), buf);

        const entry = { id, label, lat, lon, uncertaintyM, referenceImages: [relPath], imageSha256: sha256 };
        const idx = landmarks.findIndex((l) => l.id === id);
        if (idx >= 0) landmarks[idx] = entry;
        else landmarks.push(entry);

        const summary = await saveManifest(landmarks);
        sendJson(res, 201, { landmark: entry, ...summary });
      } catch (err) {
        sendJson(res, 400, { error: err.message });
      }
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
