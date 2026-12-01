import assert from "node:assert/strict";
import {test} from "node:test";
import {readFileSync} from "node:fs";
import vm from "node:vm";
const controller=readFileSync(new URL("../app/src/main/assets/lan/controller.js",import.meta.url),"utf8").replace(/\r\n/g,"\n");
function extract(start,end){
  const from=controller.indexOf(start), to=controller.indexOf(end,from);
  assert.ok(from>=0 && to>from,"production controller fixture boundary missing");
  return controller.slice(from,to);
}
const handler=extract("function trustedRealPosition(", "\nconst MAP_LOAD_TIMEOUT_MS")+"\n"+
  extract("let restoreRealBusy = false;", "\n\nconst darkQuery");
const pos={lat:20,lon:30,capturedAtMillis:Date.now()-1000,expiresAtMillis:Date.now()+60000,historical:false};
const stopped={mockActive:false,position:null,realLocationSharingApproved:true,sessionExpiresInSeconds:60,connectionPhase:"CONNECTED",realGpsState:"ready",realPosition:pos};
const moving={...stopped,mockActive:true,position:{lat:1,lon:2}};
async function run(states,{accepted=true,confirmed=true,failAt="",mapReady=true,expire=false,duplicate=false}={}){
  let fn, messages=[],focus=[],calls=[],cleared=0,reads=0;
  const context={token:"synthetic",connected:true,remoteLinkHealthy:true,sessionDeadlineMs:Date.now()+60000,
    Date,latest:null,focusRealWhenReady:false,$:()=>({addEventListener:(_,f)=>fn=f}),confirm:()=>confirmed,
    pause:async()=>{},act:async(path,body)=>{calls.push([path,body]);return accepted;},
    call:async(path)=>{calls.push([path]);if(path===failAt)throw Error("fixture disconnected");
      if(path==="/api/location/real"){if(expire)context.token=null;return {};}
      return states[Math.min(reads++,states.length-1)];},
    updateStatus:()=>{},renderMap:()=>{},
    focusMapPosition:(p,z)=>{focus.push([p,z]);return mapReady;},cameraFocus:{clear:()=>cleared++},setMessage:m=>messages.push(m)};
  vm.runInNewContext(handler,context);if(duplicate)await Promise.all([fn(),fn()]);else await fn();return {messages,focus,calls,cleared,reads};
}
test("successful delayed restoration and fresh authorised fix centres once",async()=>{
 const a=await run([moving,stopped,{...stopped,realGpsState:"locating",realPosition:null},stopped]);
 assert.equal(a.focus.length,1);assert.equal(a.focus[0][0],pos);assert.equal(a.calls.filter(x=>x[0]==="/api/location/real").length,1);
});
test("confirmation cancelled or restore rejected never reads real location",async()=>{
 for(const opts of [{confirmed:false},{accepted:false}]){const a=await run([stopped],opts);assert.equal(a.focus.length,0);assert.equal(a.calls.some(x=>x[0]==="/api/location/real"),false);}
});
test("unconfirmed stop never requests location",async()=>{const a=await run([moving]);assert.equal(a.focus.length,0);assert.equal(a.reads,8);assert.equal(a.calls.some(x=>x[0]==="/api/location/real"),false);});
test("not authorised at stop",async()=>{const a=await run([{...stopped,realLocationSharingApproved:false}]);assert.equal(a.focus.length,0);assert.equal(a.calls.some(x=>x[0]==="/api/location/real"),false);});
test("revoked sharing after request",async()=>{const a=await run([stopped,{...stopped,realLocationSharingApproved:false}]);assert.equal(a.focus.length,0);});
test("expired session after request",async()=>{const a=await run([stopped],{expire:true});assert.equal(a.focus.length,0);});
test("expired server state",async()=>{const a=await run([stopped,{...stopped,sessionExpiresInSeconds:0}]);assert.equal(a.focus.length,0);});
test("historical or unavailable never centres",async()=>{for(const state of [{...stopped,realPosition:{...pos,historical:true}},{...stopped,realGpsState:"unavailable",realPosition:null}]){const a=await run([stopped,state]);assert.equal(a.focus.length,0);}});
test("network failure during request or state read",async()=>{for(const failAt of ["/api/location/real","/api/state"]){const a=await run([stopped],{failAt});assert.equal(a.focus.length,0);}});
test("GPS changes again after request",async()=>{const a=await run([stopped,moving]);assert.equal(a.focus.length,0);});
test("map unavailable clears deferred focus",async()=>{const a=await run([stopped],{mapReady:false});assert.equal(a.focus.length,1);assert.equal(a.cleared,1);});

test("expired or malformed coordinate cannot centre even with ready state",async()=>{
 for(const point of [{...pos,expiresAtMillis:Date.now()-1},{...pos,lat:91},{...pos,lon:181},{...pos,capturedAtMillis:NaN},{...pos,historical:undefined}]){
  const a=await run([stopped,{...stopped,realPosition:point}]);assert.equal(a.focus.length,0);
 }
});
test("double-click issues only one restore and one authorised read",async()=>{
 const a=await run([stopped],{duplicate:true});
 assert.equal(a.calls.filter(x=>x[0]==="/api/control").length,1);
 assert.equal(a.calls.filter(x=>x[0]==="/api/location/real").length,1);
 assert.equal(a.focus.length,1);
});