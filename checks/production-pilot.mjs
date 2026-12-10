import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createServer } from '../backend/api/server.mjs';

const fixtures=fileURLToPath(new URL('../backend/data/fixtures/',import.meta.url));
const server=createServer({manifestPath:path.join(fixtures,'manifest.json'),cachePath:path.join(fixtures,'descriptors_cache.npz')});
await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
const base='http://127.0.0.1:'+server.address().port;
async function scan(gps){
    const form=new FormData();
    const requestId=crypto.randomUUID();
    form.set('requestId',requestId);
    form.set('image',new Blob([await fs.readFile(path.join(fixtures,'queries','l01_query.jpg'))],{type:'image/jpeg'}),'query.jpg');
    form.set('gpsFilter','true');form.set('minRadiusM','100');form.set('adaptiveRadius','true');
    form.set('lat',String(gps.lat));form.set('lon',String(gps.lon));form.set('accuracyM','20');
    const response=await fetch(base+'/v1/localize',{method:'POST',body:form,signal:AbortSignal.timeout(45000)});
    const body=await response.json();
    assert.equal(response.status,200,JSON.stringify(body));assert.equal(body.requestId,requestId);
    assert.ok(['MATCHED','UNCERTAIN','NO_MATCH','GPS_CONFLICT','INSUFFICIENT_REFERENCE_DATA'].includes(body.decisionState));
    return body;
}
try{
    // Match startup instructions: let persistent CPU models warm before a phone scan.
    await new Promise(resolve=>setTimeout(resolve,20000));
    const near=await scan({lat:23.73015,lon:90.42015});
    console.log(JSON.stringify({case:'regional',decision:near.decisionState,algorithms:near.algorithmsExecuted,models:near.modelAvailability,latencyMs:near.latencyMs}));
    const global=await scan({lat:0,lon:0});
    assert.equal(global.modelAvailability.mixvpr,true,'Installed MixVPR must be available');
    assert.ok(global.algorithmsExecuted.includes('mixvpr'),'Global fallback must execute MixVPR');
    console.log(JSON.stringify({case:'global retrieval',decision:global.decisionState,algorithms:global.algorithmsExecuted,models:global.modelAvailability,latencyMs:global.latencyMs}));
    const metadata=await (await fetch(base+'/v1/offline-package?west=90.41&south=23.72&east=90.43&north=23.74')).json();
    assert.equal(metadata.supported,false);assert.equal(metadata.status,'metadata_only');
    console.log('PASS production requests, actual MixVPR execution and metadata_only contract');
}finally{await new Promise(resolve=>server.close(resolve));}
