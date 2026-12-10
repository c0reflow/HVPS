import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { readFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

test('pilot launcher starts with an empty survey and serves Android contracts', {timeout:30000}, async t => {
  const child=spawn(process.execPath,[fileURLToPath(new URL('../run-pilot.mjs',import.meta.url))],{
    env:{...process.env,HOST:'127.0.0.1',PORT:'0',HVPS_MANIFEST_PATH:fileURLToPath(new URL('./no-survey-for-startup-test.json',import.meta.url)),HVPS_PUBLIC_ORIGIN:''},stdio:['ignore','pipe','pipe']});
  const exit=once(child,'exit');
  t.after(async()=>{if(child.exitCode===null){child.kill();await exit;}});
  const line=await Promise.race([once(child.stdout,'data').then(([b])=>String(b)),exit.then(()=>{throw Error('Pilot exited before listening')})]);
  const base=line.match(/http:\/\/127\.0\.0\.1:\d+/)?.[0];
  assert.ok(base,'loopback startup');assert.match(line,/0 surveyed landmarks/);
  assert.equal((await (await fetch(base+'/health')).json()).status,'ok');
  const address=await (await fetch(base+'/v1/address?lat=23.7301&lon=90.4201')).json();
  assert.equal(address.status,'unknown');
  const jpeg=await readFile(new URL('../backend/data/fixtures/queries/l01_query.jpg',import.meta.url));
  const form=new FormData();form.set('requestId','pilot-empty');form.set('image',new Blob([jpeg],{type:'image/jpeg'}),'scan.jpg');
  const scan=await (await fetch(base+'/v1/localize',{method:'POST',body:form})).json();
  assert.equal(scan.requestId,'pilot-empty');
  assert.equal(scan.status,'no_match');
  assert.equal(scan.decisionState,'INSUFFICIENT_REFERENCE_DATA');
  assert.equal(scan.candidateCount,0);
  assert.deepEqual(scan.algorithmsExecuted,[]);
  assert.equal(scan.lat,undefined);
  assert.equal(scan.lon,undefined);
  const session=await (await fetch(base+'/v1/shares',{method:'POST',body:'{}',headers:{'Content-Type':'application/json'}})).json();
  const endpoint=base+'/v1/shares/'+session.id;
  const headers={'Content-Type':'application/json',Authorization:'Bearer '+session.writeToken};
  const body=JSON.stringify({lat:23,lon:90,accuracyMeters:null,source:'gps',timestamp:new Date().toISOString()});
  assert.equal((await fetch(endpoint+'/position',{method:'PUT',headers,body})).status,204);
  assert.equal((await (await fetch(session.viewerUrl,{headers:{Accept:'application/json'}})).json()).position.lat,23);
  assert.equal((await fetch(endpoint,{method:'DELETE',headers})).status,204);
  assert.equal((await fetch(session.viewerUrl)).status,404);
});
