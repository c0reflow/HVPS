import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from '../backend/api/server.mjs';

const fixtures=fileURLToPath(new URL('../backend/data/fixtures/',import.meta.url));

async function start(t,options){
    const server=createServer({workerTimeoutMs:45000,...options});
    await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
    t.after(()=>new Promise(resolve=>server.close(resolve)));
    return 'http://127.0.0.1:'+server.address().port;
}
async function scan(base,image,fields={}){
    const id='integration-'+crypto.randomUUID();
    const form=new FormData();
    form.set('requestId',id);
    form.set('image',new Blob([image],{type:'image/jpeg'}),'capture.jpg');
    for(const [name,value] of Object.entries(fields))form.set(name,String(value));
    const response=await fetch(base+'/v1/localize',{method:'POST',body:form});
    const body=await response.json();
    assert.equal(response.status,200,JSON.stringify(body));
    assert.equal(body.requestId,id);
    return body;
}
function telemetry(body){
    for(const field of ['decisionState','gpsConflict','searchRadiusM','candidateCount','algorithmsExecuted','modelAvailability','latencyMs'])
        assert.ok(Object.hasOwn(body,field),'Missing '+field);
    assert.ok(Array.isArray(body.algorithmsExecuted));
    assert.ok(Number.isFinite(body.searchRadiusM) && body.searchRadiusM>=0);
    assert.ok(Number.isInteger(body.candidateCount) && body.candidateCount>=0);
    assert.ok(body.latencyMs>=0);
    if(body.modelAvailability.mixvpr===false)assert.ok(!body.algorithmsExecuted.includes('mixvpr'));
}
test('production hybrid endpoint outcomes',{timeout:180000},async t=>{
    const query=await fs.readFile(path.join(fixtures,'queries','l01_query.jpg'));
    const base=await start(t,{manifestPath:path.join(fixtures,'manifest.json'),cachePath:path.join(fixtures,'descriptors_cache.npz')});
    await t.test('MATCHED reports actual algorithms and compact retrieval telemetry',async()=>{
        const body=await scan(base,query,{lat:23.73015,lon:90.42015,accuracyM:15,gpsFilter:true,minRadiusM:100,adaptiveRadius:true});
        telemetry(body);
        assert.equal(body.decisionState,'MATCHED');
        assert.equal(body.source,'visual_vicinity');
        assert.ok(body.algorithmsExecuted.includes('sift_bfmatcher'));
        assert.ok(body.algorithmsExecuted.includes('geometric_verification'));
        assert.ok(body.uncertaintyM>=0);
        assert.equal(body.searchRadiusM,100);
        assert.ok(body.candidateCount>0);
    });
    await t.test('GPS_CONFLICT reports expanded active radius and candidate count',async()=>{
        const body=await scan(base,query,{lat:23.733,lon:90.42015,accuracyM:10,gpsFilter:true,minRadiusM:100,adaptiveRadius:true});
        telemetry(body);
        assert.equal(body.decisionState,'GPS_CONFLICT');
        assert.equal(body.gpsConflict,true);
        assert.ok(body.searchRadiusM>=250,'Expanded search must report active radius');
        assert.ok(body.candidateCount>0,'Expanded candidates must be counted');
    });
    await t.test('NO_MATCH is structured in visual-only mode',async()=>{
        const negative=await fs.readFile(path.join(fixtures,'queries','unrelated.jpg'));
        const body=await scan(base,negative,{gpsFilter:false,minRadiusM:100,adaptiveRadius:true});
        telemetry(body);
        assert.equal(body.decisionState,'NO_MATCH');
        assert.equal(body.lat,undefined);
    });
    const directory=await fs.mkdtemp(path.join(os.tmpdir(),'hvps-hybrid-decisions-'));
    t.after(()=>fs.rm(directory,{recursive:true,force:true}));
    await t.test('INSUFFICIENT_REFERENCE_DATA has no fabricated position',async()=>{
        const manifest=path.join(directory,'empty.json');
        await fs.writeFile(manifest,'{"landmarks":[]}');
        const empty=await start(t,{manifestPath:manifest,cachePath:path.join(directory,'empty.npz')});
        const body=await scan(empty,query);
        telemetry(body);
        assert.equal(body.decisionState,'INSUFFICIENT_REFERENCE_DATA');
        assert.equal(body.candidateCount,0);
        assert.equal(body.lat,undefined);
    });
    await t.test('UNCERTAIN rejects two indistinguishable landmark identities',async()=>{
        await fs.mkdir(path.join(directory,'references'));
        await fs.copyFile(path.join(fixtures,'references','l01.jpg'),path.join(directory,'references','same-view.jpg'));
        const manifest=path.join(directory,'ambiguous.json');
        await fs.writeFile(manifest,JSON.stringify({landmarks:[
            {id:'AMB-A',label:'Ambiguous A',lat:23.7301,lon:90.4201,uncertaintyM:15,referenceImages:['references/same-view.jpg']},
            {id:'AMB-B',label:'Ambiguous B',lat:23.7303,lon:90.4201,uncertaintyM:15,referenceImages:['references/same-view.jpg']}
        ]}));
        const ambiguous=await start(t,{manifestPath:manifest,cachePath:path.join(directory,'ambiguous.npz')});
        const body=await scan(ambiguous,query,{gpsFilter:false});
        telemetry(body);
        assert.equal(body.decisionState,'UNCERTAIN');
        assert.equal(body.status,'no_match');
        assert.equal(body.lat,undefined);
    });
});
