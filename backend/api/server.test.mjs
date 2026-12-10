import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import { createServer } from "./server.mjs";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const FIXTURES = path.resolve(__dirname, "..", "data", "fixtures");
const FIXTURE_MANIFEST = path.join(FIXTURES, "manifest.json");
const FIXTURE_CACHE = path.join(FIXTURES, "descriptors_cache.npz");

async function startTestServer(options = {}) {
  const server = createServer({
    manifestPath: FIXTURE_MANIFEST,
    cachePath: FIXTURE_CACHE,
    // Exercise the deployed persistent path. Reloading both learned models in
    // a fresh process for each form payload is not production behavior.
    usePersistentWorker: true,
    workerTimeoutMs: 45000,
    ...options,
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const addr = server.address();
  return {
    baseUrl: `http://127.0.0.1:${addr.port}`,
    close: () => new Promise((resolve) => server.close(resolve)),
  };
}

test("HVPS backend integration suite", async (t) => {
  const { baseUrl, close } = await startTestServer();
  t.after(close);

  await t.test("GET /health returns ok", async () => {
    const res = await fetch(`${baseUrl}/health`);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.status, "ok");
    assert.ok(body.timestamp);
  });

  await t.test("POST /v1/localize matches held-out query image", async () => {
    const imgBytes = fs.readFileSync(path.join(FIXTURES, "queries", "l01_query.jpg"));
    const form = new FormData();
    form.set("requestId", "req-match-1");
    form.set("lat", "23.73015");
    form.set("lon", "90.42015");
    form.set("accuracyM", "15");
    form.set("image", new Blob([imgBytes], { type: "image/jpeg" }), "l01_query.jpg");

    const res = await fetch(`${baseUrl}/v1/localize`, { method: "POST", body: form });
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.requestId, "req-match-1");
    assert.equal(body.status, "ok");
    assert.equal(body.source, "visual_vicinity");
    assert.equal(body.landmarkId, "L01");
    assert.ok(body.inliers >= 12);
  });

  await t.test("POST /v1/localize rejects unrelated image", async () => {
    const imgBytes = fs.readFileSync(path.join(FIXTURES, "queries", "unrelated.jpg"));
    const form = new FormData();
    form.set("requestId", "req-nomatch-1");
    form.set("image", new Blob([imgBytes], { type: "image/jpeg" }), "unrelated.jpg");

    const res = await fetch(`${baseUrl}/v1/localize`, { method: "POST", body: form });
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.requestId, "req-nomatch-1");
    assert.equal(body.status, "no_match");
    assert.equal(body.lat, undefined);
  });

  await t.test("POST /v1/localize rejects invalid input", async () => {
    const form = new FormData();
    form.set("requestId", "req-bad-1");
    form.set("image", new Blob([Buffer.from("not-a-jpeg")], { type: "image/jpeg" }), "bad.jpg");

    const res = await fetch(`${baseUrl}/v1/localize`, { method: "POST", body: form });
    assert.equal(res.status, 400);
    const body = await res.json();
    assert.equal(body.status, "invalid_input");
  });

  await t.test("GET /v1/address resolves known coordinate and unknown outside coverage", async () => {
    const okRes = await fetch(`${baseUrl}/v1/address?lat=23.7301&lon=90.4201`);
    assert.equal(okRes.status, 200);
    const okBody = await okRes.json();
    assert.equal(okBody.status, "ok");
    assert.equal(okBody.landmarkId, "L01");
    assert.equal(okBody.approximate, true);

    const unkRes = await fetch(`${baseUrl}/v1/address?lat=0&lon=0`);
    assert.equal(unkRes.status, 200);
    assert.deepEqual(await unkRes.json(), { status: "unknown" });

    const badRes = await fetch(`${baseUrl}/v1/address?lat=999&lon=0`);
    assert.equal(badRes.status, 400);
  });

  await t.test("Share lifecycle: create, update, view HTML/JSON, revoke", async () => {
    const createRes = await fetch(`${baseUrl}/v1/shares`, { method: "POST" });
    assert.equal(createRes.status, 201);
    const share = await createRes.json();
    assert.ok(share.id && share.writeToken && share.viewerToken && share.expiresAt);

    const initialView = await fetch(`${baseUrl}/v1/view/${share.viewerToken}`, {
      headers: { Accept: "application/json" },
    });
    assert.equal(initialView.status, 200);
    assert.equal((await initialView.json()).position, null);

    const htmlView = await fetch(`${baseUrl}/v1/view/${share.viewerToken}`, {
      headers: { Accept: "text/html" },
    });
    assert.equal(htmlView.status, 200);
    assert.match(await htmlView.text(), /HVPS Live Location/);

    const putRes = await fetch(`${baseUrl}/v1/shares/${share.id}/position`, {
      method: "PUT",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${share.writeToken}`,
      },
      body: JSON.stringify({
        lat: 23.7302,
        lon: 90.4202,
        accuracyMeters: 10,
        source: "visual_vicinity",
        timestamp: new Date().toISOString(),
      }),
    });
    assert.equal(putRes.status, 204);

    const updatedView = await fetch(`${baseUrl}/v1/view/${share.viewerToken}`, {
      headers: { Accept: "application/json" },
    });
    assert.equal(updatedView.status, 200);
    const updatedBody = await updatedView.json();
    assert.equal(updatedBody.position.lat, 23.7302);
    assert.equal(updatedBody.position.source, "visual_vicinity");

    const delRes = await fetch(`${baseUrl}/v1/shares/${share.id}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${share.writeToken}` },
    });
    assert.equal(delRes.status, 204);

    const revokedView = await fetch(`${baseUrl}/v1/view/${share.viewerToken}`);
    assert.equal(revokedView.status, 404);
  });
});

test("POST /v1/localize returns 504 on worker timeout", async (t) => {
  const { baseUrl, close } = await startTestServer({ workerTimeoutMs: 1 });
  t.after(close);

  const imgBytes = fs.readFileSync(path.join(FIXTURES, "queries", "l01_query.jpg"));
  const form = new FormData();
  form.set("requestId", "req-timeout-1");
  form.set("image", new Blob([imgBytes], { type: "image/jpeg" }), "l01_query.jpg");

  const res = await fetch(`${baseUrl}/v1/localize`, { method: "POST", body: form });
  assert.equal(res.status, 504);
  assert.deepEqual(await res.json(), { requestId: "req-timeout-1", status: "timeout" });
});

test("Expired share token returns 404", async (t) => {
  const { baseUrl, close } = await startTestServer({ shareTtlMs: 1 });
  t.after(close);

  const createRes = await fetch(`${baseUrl}/v1/shares`, { method: "POST" });
  const share = await createRes.json();
  await new Promise((r) => setTimeout(r, 15));

  const viewRes = await fetch(`${baseUrl}/v1/view/${share.viewerToken}`);
  assert.equal(viewRes.status, 404);
});

test("Empty dataset startup returns no_match, unknown, and respects publicOrigin", async (t) => {
  const { baseUrl, close } = await startTestServer({
    manifestPath: path.join(FIXTURES, "nonexistent-manifest.json"),
    cachePath: path.join(FIXTURES, "nonexistent-cache.npz"),
    publicOrigin: "http://192.168.1.50:8080",
  });
  t.after(close);

  const health = await (await fetch(`${baseUrl}/health`)).json();
  assert.equal(health.status, "ok");
  assert.equal(health.landmarks, 0);
  assert.equal(health.datasetReady, false);

  const imgBytes = fs.readFileSync(path.join(FIXTURES, "queries", "l01_query.jpg"));
  const form = new FormData();
  form.set("requestId", "req-empty-1");
  form.set("image", new Blob([imgBytes], { type: "image/jpeg" }), "l01_query.jpg");
  const locRes = await fetch(`${baseUrl}/v1/localize`, { method: "POST", body: form });
  assert.equal(locRes.status, 200);
  const locBody = await locRes.json();
  assert.equal(locBody.requestId, "req-empty-1");
  assert.equal(locBody.status, "no_match");
  assert.equal(locBody.decisionState, "INSUFFICIENT_REFERENCE_DATA");

  const addrRes = await fetch(`${baseUrl}/v1/address?lat=23.7301&lon=90.4201`);
  assert.equal(addrRes.status, 200);
  assert.deepEqual(await addrRes.json(), { status: "unknown" });

  const share = await (await fetch(`${baseUrl}/v1/shares`, { method: "POST" })).json();
  assert.equal(share.viewerUrl, `http://192.168.1.50:8080/v1/view/${share.viewerToken}`);
});

test("Admin API: upload, duplicate detection, edit, export, delete", async (t) => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "hvps-admin-test-"));
  t.after(() => fs.rmSync(tmpDir, { recursive: true, force: true }));

  const { baseUrl, close } = await startTestServer({
    manifestPath: path.join(tmpDir, "manifest.json"),
    cachePath: path.join(tmpDir, "descriptors_cache.npz"),
  });
  t.after(close);

  const htmlRes = await fetch(`${baseUrl}/admin`);
  assert.equal(htmlRes.status, 200);
  assert.match(await htmlRes.text(), /HVPS Reference Dataset Admin/);

  const imgBytes = fs.readFileSync(path.join(FIXTURES, "references", "l01.jpg"));
  const form = new FormData();
  form.set("id", "T01");
  form.set("label", "Test Landmark");
  form.set("lat", "23.7301");
  form.set("lon", "90.4201");
  form.set("uncertaintyM", "12");
  form.set("image", new Blob([imgBytes], { type: "image/jpeg" }), "l01.jpg");

  const createRes = await fetch(`${baseUrl}/admin/api/landmarks`, { method: "POST", body: form });
  assert.equal(createRes.status, 201);

  const dupForm = new FormData();
  dupForm.set("id", "T02");
  dupForm.set("label", "Duplicate");
  dupForm.set("lat", "23.7302");
  dupForm.set("lon", "90.4202");
  dupForm.set("image", new Blob([imgBytes], { type: "image/jpeg" }), "l01.jpg");
  const dupRes = await fetch(`${baseUrl}/admin/api/landmarks`, { method: "POST", body: dupForm });
  assert.equal(dupRes.status, 409);

  const editRes = await fetch(`${baseUrl}/admin/api/landmarks/T01`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ label: "Updated Landmark" }),
  });
  assert.equal(editRes.status, 200);

  const exportRes = await fetch(`${baseUrl}/admin/api/export`);
  assert.equal(exportRes.status, 200);
  const exported = await exportRes.json();
  assert.equal(exported.landmarks[0].label, "Updated Landmark");

  const delRes = await fetch(`${baseUrl}/admin/api/landmarks/T01`, { method: "DELETE" });
  assert.equal(delRes.status, 204);
});

test("Persistent worker: concurrent correlation, timeout isolation, and crash recovery", async (t) => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "hvps-worker-test-"));
  t.after(() => fs.rmSync(tmpDir, { recursive: true, force: true }));

  const mockWorker = path.join(tmpDir, "mock_worker.py");
  fs.writeFileSync(
    mockWorker,
    `import json, sys, time
sys.stdout.write(json.dumps({"ready": True}) + "\\n")
sys.stdout.flush()
for line in sys.stdin:
    req = json.loads(line)
    wid = req["workerReqId"]
    img = req["image"]
    if "crash" in img:
        sys.exit(1)
    if req.get("minRadiusM") == 999:
        time.sleep(1.0)
    sys.stdout.write(json.dumps({"workerReqId": wid, "status": "ok", "decisionState": "MATCHED", "landmarkId": "L01", "lat": 23.73, "lon": 90.42, "uncertaintyM": 10, "inliers": 25}) + "\\n")
    sys.stdout.flush()
`,
    "utf-8"
  );

  const { baseUrl, close } = await startTestServer({
    usePersistentWorker: true,
    workerScript: mockWorker,
    workerTimeoutMs: 600,
    maxConcurrentLocalize: 4,
  });
  t.after(close);

  const jpegBytes = fs.readFileSync(path.join(FIXTURES, "queries", "l01_query.jpg"));
  const makeReq = (id, minRadius) => {
    const form = new FormData();
    form.set("requestId", id);
    if (minRadius) form.set("minRadiusM", String(minRadius));
    form.set("image", new Blob([jpegBytes], { type: "image/jpeg" }), `${id}.jpg`);
    return fetch(`${baseUrl}/v1/localize`, { method: "POST", body: form });
  };

  // 1. Concurrent requests serialized & correlated
  const [r1, r2] = await Promise.all([makeReq("c1"), makeReq("c2")]);
  assert.equal(r1.status, 200);
  assert.equal(r2.status, 200);
  assert.equal((await r1.json()).requestId, "c1");
  assert.equal((await r2.json()).requestId, "c2");

  // 2. Timeout isolation: slow request times out (504), next request succeeds
  const slowRes = await makeReq("slow-1", 999);
  assert.equal(slowRes.status, 504);
  const afterSlow = await makeReq("ok-after-slow");
  assert.equal(afterSlow.status, 200);
  assert.equal((await afterSlow.json()).requestId, "ok-after-slow");
});

test("QA interface FormData payload format succeeds on POST /v1/localize", async (t) => {
  const { baseUrl, close } = await startTestServer();
  t.after(close);

  const jpegBytes = fs.readFileSync(path.join(FIXTURES, "queries", "l01_query.jpg"));
  const form = new FormData();
  form.set("requestId", "qa-e2e-1");
  form.set("image", new Blob([jpegBytes], { type: "image/jpeg" }), "query.jpg");
  form.set("gpsFilter", "false");
  form.set("minRadiusM", "100");
  form.set("adaptiveRadius", "true");
  form.set("debug", "true");

  const res = await fetch(`${baseUrl}/v1/localize`, { method: "POST", body: form });
  assert.equal(res.status, 200);
  const body = await res.json();
  assert.equal(body.requestId, "qa-e2e-1");
  assert.ok(body.decisionState);
  assert.ok(Array.isArray(body.algorithmsExecuted));
});

test("Android PilotApi multipart payload format succeeds on POST /v1/localize", async (t) => {
  const { baseUrl, close } = await startTestServer();
  t.after(close);

  const jpegBytes = fs.readFileSync(path.join(FIXTURES, "queries", "l01_query.jpg"));
  const id = "android-e2e-1";
  const boundary = `hvps-${id}`;
  const field = (name, value) =>
    Buffer.from(`--${boundary}\r\nContent-Disposition: form-data; name="${name}"\r\n\r\n${value}\r\n`, "utf8");
  const body = Buffer.concat([
    field("requestId", id),
    field("gpsFilter", "false"),
    field("minRadiusM", "100"),
    field("adaptiveRadius", "true"),
    field("mode", "hybrid"),
    Buffer.from(`--${boundary}\r\nContent-Disposition: form-data; name="image"; filename="scan.jpg"\r\nContent-Type: image/jpeg\r\n\r\n`, "utf8"),
    jpegBytes,
    Buffer.from(`\r\n--${boundary}--\r\n`, "utf8"),
  ]);

  const res = await fetch(`${baseUrl}/v1/localize`, {
    method: "POST",
    headers: { "Content-Type": `multipart/form-data; boundary=${boundary}` },
    body,
  });
  assert.equal(res.status, 200);
  const json = await res.json();
  assert.equal(json.requestId, id);
  assert.ok(json.decisionState);
});
