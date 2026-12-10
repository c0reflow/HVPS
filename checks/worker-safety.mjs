import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { pathToFileURL, fileURLToPath } from 'node:url';

const serverUrl = process.env.HVPS_REVIEW_SERVER
    ? pathToFileURL(process.env.HVPS_REVIEW_SERVER).href
    : new URL('../backend/api/server.mjs', import.meta.url).href;
const { createServer } = await import(serverUrl);
const image = await fs.readFile(new URL('../backend/data/fixtures/queries/l01_query.jpg', import.meta.url));

const python = `import json, sys, time, os, threading
threading.Timer(8, lambda: os._exit(0)).start()
print(json.dumps({"ready": True}), flush=True)
for line in sys.stdin:
    req = json.loads(line)
    radius = req.get("minRadiusM")
    if radius == 999: time.sleep(2.5)
    if radius == 888: os._exit(8)
    if radius == 777:
        sys.stderr.write("diagnostic " * 32768)
        sys.stderr.flush()
    if radius == 666:
        print(json.dumps({"workerReqId": "wrong-id", "status": "ok", "landmarkId": "WRONG"}), flush=True)
    print(json.dumps({"workerReqId": req["workerReqId"], "workerPid": os.getpid(), "status": "ok", "decisionState": "MATCHED", "source": "visual_vicinity", "landmarkId": str(radius), "lat": req.get("lat"), "lon": req.get("lon"), "uncertaintyM": req.get("accuracyM"), "adaptiveSeen": req.get("adaptiveRadius"), "gpsSeen": req.get("gpsFilter")}), flush=True)
`;

async function fixture(t, startupDelayMs = 0, startupTimeoutMs = 10000) {
    const dir = await fs.mkdtemp(path.join(os.tmpdir(), 'hvps-worker-audit-'));
    const workerScript = path.join(dir, 'worker.py');
    await fs.writeFile(workerScript, python.replace('threading.Timer(8,', `time.sleep(${startupDelayMs / 1000})\nthreading.Timer(8,`));
    const server = createServer({
        manifestPath: fileURLToPath(new URL('../backend/data/fixtures/manifest.json', import.meta.url)),
        workerScript, workerTimeoutMs: 1000, workerStartupTimeoutMs: startupTimeoutMs, maxConcurrentLocalize: 4
    });
    await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
    t.after(async () => {
        await new Promise(resolve => server.close(resolve));
        await fs.rm(dir, { recursive: true, force: true });
    });
    return async (id, radius, extra = {}, signal = undefined) => {
        const form = new FormData();
        form.set('requestId', id);
        form.set('image', new Blob([image], { type: 'image/jpeg' }), 'capture.jpg');
        for (const [key, value] of Object.entries({ minRadiusM: radius, lat: 23.73, lon: 90.42, accuracyM: 25, adaptiveRadius: false, gpsFilter: false, ...extra })) form.set(key, String(value));
        const response = await fetch('http://127.0.0.1:' + server.address().port + '/v1/localize', { method: 'POST', body: form, signal });
        return { status: response.status, body: await response.json() };
    };
}

test('worker concurrency correlates payloads and forwards request parameters', { timeout: 12000 }, async t => {
    const request = await fixture(t);
    const [first, second] = await Promise.all([request('first', 101), request('second', 202)]);
    assert.equal(first.status, 200); assert.equal(second.status, 200);
    assert.equal(first.body.landmarkId, '101'); assert.equal(second.body.landmarkId, '202');
    assert.equal(first.body.adaptiveSeen, false); assert.equal(first.body.gpsSeen, false);
    assert.equal(first.body.uncertaintyM, 25);
    assert.equal(first.body.workerPid, second.body.workerPid, 'worker is reused across requests');
});

test('queued request survives predecessor timeout and old process exit', { timeout: 12000 }, async t => {
    const request = await fixture(t);
    const slow = request('slow', 999);
    await new Promise(resolve => setTimeout(resolve, 100));
    const queued = request('queued-after-timeout', 202);
    assert.equal((await slow).status, 504);
    const result = await queued;
    assert.equal(result.status, 200, JSON.stringify(result));
    assert.equal(result.body.landmarkId, '202');
});

test('worker crash rejects active request and recovers queued request', { timeout: 12000 }, async t => {
    const request = await fixture(t);
    const [crash, next] = await Promise.all([request('crash', 888), request('after-crash', 303)]);
    assert.notEqual(crash.status, 200);
    assert.equal(next.status, 200, JSON.stringify(next));
    assert.equal(next.body.landmarkId, '303');
});

test('mismatched worker response is ignored', { timeout: 12000 }, async t => {
    const request = await fixture(t);
    const result = await request('wrong-id-before-correct', 666);
    assert.equal(result.status, 200);
    assert.equal(result.body.landmarkId, '666');
});

test('worker diagnostic stderr cannot block request progress', { timeout: 12000 }, async t => {
    const request = await fixture(t);
    const result = await request('stderr', 777);
    assert.equal(result.status, 200, JSON.stringify(result));
    assert.equal(result.body.landmarkId, '777');
});

test('client cancellation cannot corrupt the next queued result', { timeout: 12000 }, async t => {
    const request = await fixture(t);
    const controller = new AbortController();
    const cancelled = request('cancelled', 999, {}, controller.signal).catch(error => error);
    await new Promise(resolve => setTimeout(resolve, 100));
    controller.abort();
    assert.ok((await cancelled) instanceof Error);
    const result = await request('after-cancellation', 404);
    assert.equal(result.status, 200, JSON.stringify(result));
    assert.equal(result.body.landmarkId, '404');
});

test('worker startup does not consume its request execution deadline', { timeout: 12000 }, async t => {
    const request = await fixture(t, 1500);
    const result = await request('after-slow-startup', 404);
    assert.equal(result.status, 200, JSON.stringify(result));
    assert.equal(result.body.landmarkId, '404');
});

test('worker startup is bounded independently', { timeout: 12000 }, async t => {
    const request = await fixture(t, 2000, 500);
    const result = await request('startup-timeout', 404);
    assert.equal(result.status, 504, JSON.stringify(result));
});
