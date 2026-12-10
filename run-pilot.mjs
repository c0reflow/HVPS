// Local pilot entry point. The backend owns dataset loading and all API behavior.
import { createServer } from './backend/api/server.mjs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { existsSync } from 'node:fs';

const backend=fileURLToPath(new URL('./backend/',import.meta.url));
const survey=process.env.HVPS_DATASET_DIR || path.join(backend,'data','survey');
const manifestPath=path.resolve(process.env.HVPS_MANIFEST_PATH || path.join(survey,'manifest.json'));
const relative=path.relative(path.join(backend,'data','fixtures'),manifestPath);
if(relative==='' || (!relative.startsWith('..'+path.sep) && !path.isAbsolute(relative)))
  throw Error('Select a surveyed manifest. Synthetic landmarks belong in the test suite.');
const host=process.env.HOST || '127.0.0.1';
const port=Number(process.env.PORT ?? 8080);
const server=createServer({manifestPath});
server.listen(port,host,()=>console.log('HVPS ready at http://'+host+':'+server.address().port+
  (existsSync(manifestPath)?' (survey manifest loaded)':' (0 surveyed landmarks)')));

