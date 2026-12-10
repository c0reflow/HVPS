import test from 'node:test';
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { fileURLToPath } from 'node:url';

for(const state of ['MATCHED','UNCERTAIN','NO_MATCH','GPS_CONFLICT','INSUFFICIENT_REFERENCE_DATA']){
    test('explicit Android test service '+state,{timeout:10000},async t=>{
        const child=spawn(process.execPath,[fileURLToPath(new URL('./android-fixture-server.mjs',import.meta.url))],{
            env:{...process.env,HOST:'127.0.0.1',PORT:'0',HVPS_FIXTURE_STATE:state,HVPS_FIXTURE_DELAY_MS:'10'},stdio:['ignore','pipe','pipe']});
        const stopped=once(child,'exit');
        t.after(async()=>{if(child.exitCode===null){child.kill();await stopped;}});
        const [line]=await once(child.stdout,'data');
        const url=String(line).match(/http:\/\/127\.0\.0\.1:\d+/)[0];
        const form=new FormData();form.set('requestId','fixture-check');form.set('gpsFilter','false');
        form.set('image',new Blob([new Uint8Array([255,216,255,217])],{type:'image/jpeg'}),'fixture.jpg');
        const response=await fetch(url+'/v1/localize',{method:'POST',body:form});
        const body=await response.json();
        assert.equal(body.decisionState,state);assert.equal(body.isFixture,true);assert.equal(body.requestId,'fixture-check');
        assert.deepEqual(body.algorithmsExecuted,[]);
        const offline=await (await fetch(url+'/v1/offline-package')).json();
        assert.equal(offline.status,'metadata_only');assert.equal(offline.supported,false);
    });
}
