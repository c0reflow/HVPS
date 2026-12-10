// Integration launcher. Only an explicitly supplied survey can enable real matches.
import { createServer } from './backend/api/server.mjs';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, writeFileSync, readFileSync, existsSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.dirname(fileURLToPath(import.meta.url));
const backend = path.join(root, 'backend');
const pythonBin = process.env.HVPS_PYTHON || path.join(backend, '.venv',
  ...(process.platform === 'win32' ? ['Scripts', 'python.exe'] : ['bin', 'python']));
const directory = mkdtempSync(path.join(tmpdir(), 'hvps-pilot-'));
process.on('exit', () => rmSync(directory, { recursive: true, force: true }));
const configured = process.env.HVPS_MANIFEST;
const manifestPath = configured ? path.resolve(configured) : path.join(directory, 'manifest.json');
if (!configured) writeFileSync(manifestPath, '{"landmarks":[]}');
const manifest = JSON.parse(readFileSync(manifestPath, 'utf8'));
const landmarks = Array.isArray(manifest) ? manifest : manifest.landmarks;
if (!Array.isArray(landmarks)) throw Error('Expected a landmark list');
if (configured && path.relative(path.join(backend,'data','fixtures'),manifestPath).split(path.sep)[0] !== '..')
  throw Error('Use surveyed data for pilot startup. Fixtures are for the backend test suite.');
for (const lm of landmarks) {
  if (!lm.id || !Number.isFinite(lm.lat) || Math.abs(lm.lat)>90 || !Number.isFinite(lm.lon) || Math.abs(lm.lon)>180 ||
      !Number.isFinite(lm.uncertaintyM) || lm.uncertaintyM<0 || !lm.referenceImages?.length)
    throw Error('Invalid surveyed landmark record');
}
const cachePath = path.join(directory, 'survey.npz');
if (!existsSync(pythonBin)) throw Error('Set HVPS_PYTHON to the OpenCV Python executable');
const imported = JSON.parse(execFileSync(pythonBin, [path.join(backend, 'vision','importer.py'),
  '--manifest', manifestPath, '--cache', cachePath], { encoding:'utf8' }));
const references = landmarks.reduce((sum, lm) => sum+lm.referenceImages.length,0);
if (imported.cachedRefs !== references) throw Error('A reference could not be indexed');
const server = createServer({ manifestPath, cachePath, pythonBin });
const host = process.env.HOST || '127.0.0.1';
const port = Number(process.env.PORT ?? 8080);
server.listen(port, host, () => console.log('HVPS ready at http://'+host+':'+server.address().port+' ('+imported.landmarks+' surveyed landmarks)'));

