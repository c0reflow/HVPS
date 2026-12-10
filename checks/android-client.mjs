// Run after assembleDebug with the compiled Android client classes on the supplied Java classpath.
import { createServer } from '../backend/api/server.mjs';
import { fileURLToPath } from 'node:url';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
const fixtures=fileURLToPath(new URL('../backend/data/fixtures/',import.meta.url));
const server=createServer({manifestPath:fixtures+'/manifest.json',cachePath:fixtures+'/descriptors_cache.npz'});
await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
try {
  const {stdout}=await promisify(execFile)(process.argv[2],['-cp',process.argv[3],'AndroidClientChecks',
    'http://127.0.0.1:'+server.address().port,fixtures+'/queries'],{timeout:30000});
  process.stdout.write(stdout);
} finally { await new Promise(resolve=>server.close(resolve)); }

