// Explicit test service. Never used as an automatic fallback by the Android app.
import http from 'node:http';
import { Readable } from 'node:stream';
const states=new Set(['MATCHED','UNCERTAIN','NO_MATCH','GPS_CONFLICT','INSUFFICIENT_REFERENCE_DATA']);
const state=process.env.HVPS_FIXTURE_STATE || 'MATCHED';
if(!states.has(state))throw Error('Unknown fixture state');
const delay=Math.min(30000,Math.max(0,Number(process.env.HVPS_FIXTURE_DELAY_MS || 1500)));
const server=http.createServer(async(req,res)=>{
    function send(code,body){if(res.destroyed)return;res.writeHead(code,{'Content-Type':'application/json'});res.end(JSON.stringify(body));}
    try{
        const pathname=new URL(req.url,'http://fixture.invalid').pathname;
        if(pathname==='/health')return send(200,{status:'ok',datasetReady:true,isFixture:true});
        if(pathname==='/v1/offline-package')return send(200,{status:'metadata_only',supported:false,isFixture:true,landmarks:[]});
        if(req.method!=='POST' || pathname!=='/v1/localize')return send(404,{status:'not_found',isFixture:true});
        let size=0;
        const parts=[];
        for await(const part of req){size+=part.length;if(size>2100000)return send(413,{status:'invalid_input'});parts.push(part);}
        const request=new Request('http://fixture.invalid/v1/localize',{method:'POST',headers:req.headers,body:Buffer.concat(parts),duplex:'half'});
        const form=await request.formData();
        await new Promise(resolve=>setTimeout(resolve,delay));
        const assisted=form.get('gpsFilter')!=='false';
        const accuracy=Math.max(0,Number(form.get('accuracyM') || 25));
        const body={requestId:String(form.get('requestId') || ''),isFixture:true,
            status:state==='MATCHED'?'ok':'no_match',decisionState:state,gpsConflict:state==='GPS_CONFLICT',
            searchRadiusM:assisted?Math.max(100,2*accuracy):0,candidateCount:state==='INSUFFICIENT_REFERENCE_DATA'?0:2,
            algorithmsExecuted:[],modelAvailability:{sift:false,xfeat:false,mixvpr:false},latencyMs:delay,
            rejectionReason:state==='MATCHED'?null:'test_fixture_'+state.toLowerCase()};
        if(state==='MATCHED')Object.assign(body,{source:'visual_vicinity',landmarkId:'TEST-FIXTURE',label:'TEST FIXTURE',
            lat:Number(form.get('lat') || 0),lon:Number(form.get('lon') || 0),uncertaintyM:25,inliers:0});
        send(200,body);
    }catch{send(400,{status:'invalid_input',isFixture:true});}
});
const host=process.env.HOST || '127.0.0.1';
server.listen(Number(process.env.PORT || 8081),host,()=>console.log('TEST FIXTURE '+state+' at http://'+host+':'+server.address().port));
