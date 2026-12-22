import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import { BRIGHT_STYLE_URL, samePosition, samePointSequence, currentPosition, createCameraFocus, visibleMapPadding, countryFlagPath, destinationTime, createDestinationTimeBatch, refreshDestinationClocks, refreshDestinationClock, routePresentation, appliedSpeedLabel, createRouteArrivalNotice, routeCameraPoint, routeLegGeometry, renderChangedRouteLegs, sessionRenewalPrompt } from "../app/src/main/assets/lan/map-ui-policy.mjs";

test("route layer equality keeps exact point order across independent polls", () => {
  const first = {lat: 25, lon: 121};
  const second = {lat: 25.01, lon: 121};
  assert.equal(samePointSequence(null, []), false);
  assert.equal(samePointSequence([first, second], [{...first}, {...second}]), true);
  assert.equal(samePointSequence([first, second], [second, first]), false);
  assert.equal(samePointSequence([first], [{...first, lat: 25.00000001}]), false);
  assert.equal(samePointSequence([first, second], []), false);
});

test("active route leg is display-only and disappears outside the current online route",()=>{
  const a={lat:0,lon:0}, b={lat:0,lon:1}, c={lat:0,lon:2};
  const state={mode:"ROUTE",phase:"MOVING",completedGeometry:[a,b],activeLegGeometry:[b,c]};
  assert.deepEqual(routeLegGeometry(state,"ROUTE"),{completed:[a,b],active:[b,c]});
  assert.deepEqual(routeLegGeometry({...state,phase:"PAUSED"},"ROUTE"),{completed:[a,b],active:[b,c]});
  for(const [s,m,online] of [[state,"TELEPORT",true],[state,"ROUTE",false],[{...state,phase:"PARKED"},"ROUTE",true],[{...state,mode:"TELEPORT"},"ROUTE",true]]) {
    assert.deepEqual(routeLegGeometry(s,m,online),{completed:[],active:[]});
  }
  assert.deepEqual(routeLegGeometry({...state,activeLegGeometry:[b,{lat:Infinity,lon:0}]},"ROUTE").active,[]);
});
test("leg layers update independently, preserving initial, clear and style reset behavior",()=>{
  const a={lat:0,lon:0}, b={lat:0,lon:1}, c={lat:0,lon:2};
  const initial={completed:[a,b],active:[b,c]};
  const calls=[];
  const run=(previous,next)=>{calls.length=0;renderChangedRouteLegs(previous,next,(kind,points)=>calls.push([kind,points]));return [...calls]};
  assert.deepEqual(run(null,initial),[["completed",initial.completed],["active",initial.active]]);
  const copy={completed:initial.completed.map(p=>({...p})),active:initial.active.map(p=>({...p}))};
  assert.deepEqual(run(initial,copy),[]);
  const activeOnly={...copy,active:[b,{...c,lon:2.000001}]};
  assert.deepEqual(run(copy,activeOnly),[["active",activeOnly.active]]);
  const completedOnly={...activeOnly,completed:[b,a]};
  assert.deepEqual(run(activeOnly,completedOnly),[["completed",completedOnly.completed]]);
  const both={completed:[a,c],active:[c,b]};
  assert.deepEqual(run(completedOnly,both),[["completed",both.completed],["active",both.active]]);
  const cleared={completed:[],active:[]};
  assert.deepEqual(run(both,cleared),[["completed",[]],["active",[]]]);
  assert.deepEqual(run(cleared,cleared),[]);
  assert.deepEqual(run(null,cleared),[["completed",[]],["active",[]]],"style reset recreates empty sources");
});

test("single-layer display changes halve redundant source calls versus prior combined repaint",()=>{
  const a={lat:0,lon:0}, b={lat:0,lon:1};
  let previous=null,before=0,after=0;
  const oldSources={},newSources={};
  for(let i=0;i<=100;i++){
    const next={completed:[a,b],active:[b,{lat:0,lon:2+i/1000}]};
    if(!previous||!samePointSequence(previous.completed,next.completed)||!samePointSequence(previous.active,next.active)){
      before+=2;Object.assign(oldSources,next);
    }
    renderChangedRouteLegs(previous,next,(kind,points)=>{after++;newSources[kind]=points;});
    assert.deepEqual(newSources,oldSources);
    previous=next;
  }
  assert.equal(before,202);
  assert.equal(after,102);
});

test("renewal prompt appears within five minutes, requires explicit action and never extends expired access",()=>{
  assert.deepEqual(sessionRenewalPrompt(301,false,false,true),{visible:false,canRequest:false});
  assert.deepEqual(sessionRenewalPrompt(300,false,false,true),{visible:true,canRequest:true});
  assert.deepEqual(sessionRenewalPrompt(120,true,false,true),{visible:false,canRequest:true});
  assert.deepEqual(sessionRenewalPrompt(120,false,true,true),{visible:true,canRequest:false});
  assert.deepEqual(sessionRenewalPrompt(120,false,false,false),{visible:true,canRequest:false});
  assert.deepEqual(sessionRenewalPrompt(0,false,true,true),{visible:false,canRequest:false});
});
test("route camera following is restricted to the current active route and healthy display",()=>{
  const point={lat:0,lon:0};
  const active={mode:"ROUTE",phase:"MOVING",mockActive:true,position:point};
  assert.deepEqual(routeCameraPoint(active,true),point);
  assert.deepEqual(routeCameraPoint({...active,phase:"PAUSED"},true),point);
  assert.equal(routeCameraPoint(active,false),null);
  for (const state of [null,{...active,phase:"PARKED"},{...active,phase:"IDLE"},
    {...active,mode:"TELEPORT"},{...active,mockActive:false},
    {...active,position:null},{...active,position:{lat:91,lon:0}},
    {...active,position:{lat:0,lon:Infinity}}]) assert.equal(routeCameraPoint(state,true),null);
});

test("route arrival notices consume only new authoritative events",()=>{
  const notice=createRouteArrivalNotice();
  const parked={phase:"PARKED",mode:"ROUTE",mockActive:true};
  const arrived={...parked,routeArrivalId:"first"};
  assert.equal(notice.observe(arrived),"hide","initial historical event is a baseline");
  assert.equal(notice.observe(arrived),"none");
  assert.equal(notice.observe({...parked,progress:{fraction:1}}),"hide","progress alone is not an arrival");
  assert.equal(notice.observe({...arrived,phase:"MOVING"}),"hide");
  assert.equal(notice.observe({...arrived,phase:"PAUSED"}),"hide");
  assert.equal(notice.observe({...arrived,mockActive:false}),"hide");
  assert.equal(notice.observe({...arrived,mode:"TELEPORT"}),"hide");
  assert.equal(notice.observe({...arrived,routeArrivalId:"second"}),"show");
  assert.equal(notice.observe({...arrived,routeArrivalId:"second"}),"none","dismissal stays final");
  assert.equal(notice.observe(parked),"hide");
  assert.equal(notice.observe({...arrived,routeArrivalId:"second"}),"none");
  notice.reset();
  assert.equal(notice.observe({...arrived,routeArrivalId:"third"}),"hide","renewal/reload cannot replay");
  assert.equal(notice.observe({...arrived,routeArrivalId:"fourth"}),"show");
});

test("display only the confirmed applied speed and distinguish resume pace", () => {
  const state = {phase:"MOVING", speedPreset:"WALK", speedKmh:1.4, speedAppliedKmh:5.2};
  assert.equal(appliedSpeedLabel(state),"已套用 5.2 km/h");
  assert.equal(appliedSpeedLabel({...state,phase:"PAUSED"}),"恢復速度 5.2 km/h");
  assert.equal(appliedSpeedLabel({...state,speedAppliedDisplay:"已套用 5.2 km/h"}),"已套用 5.2 km/h");
  assert.equal(appliedSpeedLabel({...state,speedAppliedKmh:0}),"速度待確認");
  assert.equal(appliedSpeedLabel({...state,speedAppliedKmh:NaN}),"速度待確認");
  assert.equal(appliedSpeedLabel({...state,phase:"PARKED"}),"");
  assert.equal(appliedSpeedLabel({...state,phase:"IDLE"}),"");
});

test("country flags are local PNGs with safe two-letter names",()=>{
  for (const code of ["TW","jp","US","GB","NP","XK"]) {
    const path=countryFlagPath(code);
    assert.equal(path,"/flags/"+code.toLowerCase()+".png");
    const png=readFileSync(new URL("../app/src/main/assets/lan"+path,import.meta.url));
    assert.deepEqual([...png.subarray(0,8)],[137,80,78,71,13,10,26,10]);
  }
  for (const bad of [null,"","TWN","../tw","/tw.png","1A","T/","東京"])
    assert.equal(countryFlagPath(bad),null);
});
test("destination clock writes only when the displayed value changes",()=>{
  let text = "", writes = 0;
  const clock = {
    dataset:{timeZone:"Asia/Tokyo",countryCode:"JP"},
    get textContent(){return text;},
    set textContent(value){text=value;writes++;}
  };
  const first=new Date("2026-11-22T12:00:00Z");
  for(let i=0;i<30;i++) refreshDestinationClock(clock,new Date(+first+i*2000));
  assert.equal(text,"11/22 21:00");
  assert.equal(writes,1,"unchanged polls preserve the existing text node");
  refreshDestinationClock(clock,new Date(+first+60000));
  assert.equal(text,"11/22 21:01");
  assert.equal(writes,2);
  clock.dataset.timeZone="invalid/City";clock.dataset.countryCode="";
  refreshDestinationClock(clock,first);refreshDestinationClock(clock,first);
  assert.equal(text,"—/— —:—");assert.equal(writes,3);
  clock.dataset.countryCode="TW";
  refreshDestinationClock(clock,first);
  assert.equal(text,"11/22 20:00");assert.equal(writes,4);
});

test("saved clock batch shares identical formatting but not different fallback countries",()=>{
  const first=new Date("2026-12-31T15:59:00Z");
  const zones=[["Asia/Taipei","TW"],["Asia/Tokyo","JP"],["invalid/City","TW"],
    ["invalid/City","JP"],["missing","US"]];
  const clocks=Array.from({length:500},(_,i)=>{
    const [timeZone,countryCode]=zones[i%zones.length];
    return {dataset:{timeZone,countryCode},textContent:""};
  });
  const original=Intl.DateTimeFormat.prototype.formatToParts;
  let calls=0;
  Intl.DateTimeFormat.prototype.formatToParts=function(...args) {
    calls++;return original.apply(this,args);
  };
  try {
    refreshDestinationClocks(clocks,first);
    assert.equal(calls,4,"format each valid zone/country pair once; unknown stays unknown");
    const expected=clocks.map(c=>destinationTime(c.dataset.timeZone,first,c.dataset.countryCode));
    assert.deepEqual(clocks.map(c=>c.textContent),expected);
    calls=0;
    refreshDestinationClocks(clocks,new Date(+first+60000));
    assert.equal(calls,4);
    assert.equal(clocks[0].textContent,"2027/01/01 00:00");
    assert.equal(clocks[2].textContent,clocks[0].textContent);
    assert.equal(clocks[4].textContent,"—/— —:—");
  } finally {Intl.DateTimeFormat.prototype.formatToParts=original;}
});

test("destination batch snapshots its input date and is recreated across DST",()=>{
  const first=new Date("2026-11-01T05:59:00Z");
  const batch=createDestinationTimeBatch(first);
  first.setTime(+first+60000);
  assert.equal(batch("America/New_York"),"11/01 01:59");
  assert.equal(createDestinationTimeBatch(first)("America/New_York"),"11/01 01:00");
  assert.equal(createDestinationTimeBatch(new Date(NaN))("Asia/Taipei"),"—/— —:—");
});

test("New York clock skips and repeats the transition hour", () => {
  for (const [instant, expected] of [
    ["2026-03-08T06:59:00Z", "03/08 01:59"],
    ["2026-03-08T07:00:00Z", "03/08 03:00"],
    ["2026-11-01T05:59:00Z", "11/01 01:59"],
    ["2026-11-01T06:00:00Z", "11/01 01:00"],
  ]) {
    assert.equal(destinationTime("America/New_York", new Date(instant)), expected);
  }
});

test("destination clock needs no physical GPS, respects DST and handles unknown zones",()=>{
  const winter=new Date("2026-11-22T12:00:00Z");
  const summer=new Date("2026-07-22T12:00:00Z");
  assert.equal(destinationTime("Asia/Taipei",winter),"11/22 20:00");
  assert.equal(destinationTime("Asia/Tokyo",winter),"11/22 21:00");
  assert.equal(destinationTime("America/New_York",winter),"11/22 07:00");
  assert.equal(destinationTime("America/New_York",summer),"07/22 08:00");
  assert.equal(destinationTime("Asia/Kathmandu",winter),"11/22 17:45");
  assert.equal(destinationTime("UTC",new Date("2026-11-22T00:00:00Z")),"11/22 00:00");
  for (const bad of [null,"","invalid/City","+02:00"])
    assert.equal(destinationTime(bad,winter),"—/— —:—");
  assert.equal(destinationTime(null,winter,"TW"),"11/22 20:00");
  assert.equal(destinationTime("invalid/City",winter,"jp"),"11/22 21:00");
  assert.equal(destinationTime("America/New_York",winter,"TW"),"11/22 07:00");
  for (const code of ["US","AU","CA",null,""])
    assert.equal(destinationTime(null,winter,code),"—/— —:—");
  const nextDay=new Date("2026-11-25T02:30:00Z");
  assert.equal(destinationTime("Asia/Taipei",nextDay),"11/25 10:30");
  assert.equal(destinationTime("America/Los_Angeles",nextDay),"11/24 18:30");
  const newYear=new Date("2026-12-31T16:30:00Z");
  assert.equal(destinationTime("Asia/Taipei",newYear),"2027/01/01 00:30");
  assert.equal(destinationTime("America/Los_Angeles",newYear),"2026/12/31 08:30");
});

test("destination clock reuses a bounded formatter cache without caching time or errors", async()=>{
  const {destinationTime:format}=await import("../app/src/main/assets/lan/map-ui-policy.mjs?clock-cache-regression");
  const zones=Intl.supportedValuesOf("timeZone").slice(0,33);
  assert.equal(zones.length,33);
  const Original=Intl.DateTimeFormat;
  let calls=0;
  Intl.DateTimeFormat=new Proxy(Original,{construct(target,args){calls++;return Reflect.construct(target,args);}});
  try {
    const first=new Date("2026-12-31T16:30:00Z"), next=new Date(+first+60000);
    for(const zone of zones.slice(0,32)) format(zone,first);
    assert.equal(calls,32);
    for(const zone of zones.slice(0,32)) format(zone,next);
    assert.equal(calls,32);
    format(zones[32],first); assert.equal(calls,33);
    format(zones[0],first); assert.equal(calls,34);
    format("Invalid/Zone",first); format("Invalid/Zone",first); assert.equal(calls,36);
  } finally { Intl.DateTimeFormat=Original; }
});

test("destination clock remains current across repeated use and fallback",()=>{
  const first=new Date("2026-12-31T15:59:00Z"), next=new Date(+first+60000);
  for(let i=0;i<3;i++) {
    assert.equal(destinationTime("Asia/Taipei",first),"2026/12/31 23:59");
    assert.equal(destinationTime("Asia/Taipei",next),"2027/01/01 00:00");
    assert.equal(destinationTime("Invalid/Zone",next,"TW"),"2027/01/01 00:00");
    assert.equal(destinationTime("Asia/Taipei",new Date(NaN)),"—/— —:—");
  }
});

test("parked route A cannot hide new draft or prepared route B", () => {
  const origin = {lat:0,lon:0}, a = {lat:1,lon:1}, b = {lat:2,lon:2};
  const oldRoad = [origin,a], newRoad = [origin,b];
  const stopped = {phase:"PARKED",mode:"ROUTE",geometry:oldRoad,origin,routeStops:[b]};
  const draft = routePresentation(stopped,"ROUTE",false);
  assert.deepEqual(draft.road,[]);
  assert.deepEqual(draft.draft,newRoad);
  const preview = {id:"B",loop:false,geometry:newRoad,distanceMetres:200};
  const ready = routePresentation({...stopped,previews:{ROUTE:preview}},"ROUTE",false);
  assert.equal(ready.prepared,preview);
  assert.deepEqual(ready.road,newRoad);
  const stale = routePresentation({...stopped,previews:{ROUTE:{...preview,canStart:false}}},"ROUTE",false);
  assert.deepEqual(stale.road,newRoad,"stale start retains drawing");
  assert.equal(stale.prepared.canStart,false);
  assert.deepEqual(ready.draft,[]);
  for (const state of [{...stopped,planning:true,previews:{ROUTE:preview}},
                       {...stopped,previews:{ROUTE:{...preview,loop:true}}}]) {
    const pending = routePresentation(state,"ROUTE",false);
    assert.equal(pending.prepared,null);
    assert.deepEqual(pending.road,[]);
    assert.deepEqual(pending.draft,newRoad);
  }
  assert.deepEqual(routePresentation({...stopped,routeStops:[]},"ROUTE",false).draft,[]);
  assert.deepEqual(routePresentation({...stopped,previews:{ROUTE:preview}},"TELEPORT",false).road,[]);
});

test("active and paused route geometry remains visible only in route mode", () => {
  const a = {lat:0,lon:0}, b = {lat:1,lon:1};
  for (const phase of ["MOVING","PAUSED"]) {
    const state = {phase,mode:"ROUTE",geometry:[a,b],origin:a,routeStops:[b]};
    assert.deepEqual(routePresentation(state,"ROUTE",false),{
      active:true,prepared:null,road:[a,b],draft:[]
    });
    assert.deepEqual(routePresentation(state,"TELEPORT",false).road,[]);
  }
});

const taipei = {lat:25.033,lon:121.5654};
const tokyo = {lat:35.681236,lon:139.767125};
const mapStub = (width = 600,height = 400) => {
  const calls = [];
  return {calls, getContainer:()=>({getBoundingClientRect:()=>({width,height})}),
    stop:()=>calls.push("stop"), resize:()=>calls.push("resize"), getZoom:()=>16,
    jumpTo:opts=>calls.push(opts)};
};

test("accepted teleport moves camera synchronously, without fly or state/tile wait", () => {
  const camera = createCameraFocus(), map = mapStub();
  camera.request(tokyo);
  assert.equal(camera.flush(map),true);
  assert.deepEqual(map.calls,["stop","resize",{
    center:[tokyo.lon,tokyo.lat],zoom:16,padding:{top:0,right:0,bottom:0,left:0}
  }]);
  assert.equal(camera.flush(map),false); // never recenter on later polls
});
test("unmeasured or unavailable map keeps only the most recent request", () => {
  const camera = createCameraFocus();
  camera.request(taipei); assert.equal(camera.flush(null),false);
  assert.equal(camera.flush(mapStub(0,0)),false);
  camera.request(tokyo);
  const map = mapStub();
  assert.equal(camera.flush(map),true);
  assert.deepEqual(map.calls[2].center,[tokyo.lon,tokyo.lat]);
});
const rect = (left,top,width,height) => ({left,top,width,height,right:left+width,bottom:top+height});
test("desktop floating drawer changes only the explicit camera padding, not the canvas",()=>{
  const canvas = rect(0,0,1280,800);
  const tools = rect(1224,580,44,190);
  const rail = rect(12,90,62,185);
  const panel = rect(914,67,354,490);
  const collapsed = rect(1224,67,44,44);
  const openPadding = visibleMapPadding(canvas,[rail,panel,tools]);
  const closedPadding = visibleMapPadding(canvas,[rail,collapsed,tools]);
  assert.ok(openPadding.right > closedPadding.right);
  const camera = createCameraFocus(), map = mapStub(1280,800);
  let measures=0;
  const getPadding=()=>{measures++;return openPadding};
  assert.equal(camera.flush(map,getPadding),false);
  assert.equal(measures,0);
  camera.request(tokyo);
  assert.equal(camera.flush(map,getPadding),true);
  assert.deepEqual(map.calls[2].padding,openPadding);
  assert.equal(camera.flush(map,()=>{throw Error("drawer toggled without a focus")}),false);
  assert.equal(map.calls.length,3);
});
test("mobile safe target avoids the floating sheet and the stationary right controls",()=>{
  const canvas = rect(0,0,390,844);
  const overlays=[rect(8,8,322,64),rect(8,78,242,50),
    rect(8,420,324,330),rect(338,560,44,190),rect(8,756,374,64)];
  const p=visibleMapPadding(canvas,overlays);
  const x=(p.left+canvas.width-p.right)/2,y=(p.top+canvas.height-p.bottom)/2;
  assert.ok(x>=0&&x<=canvas.width&&y>=0&&y<=canvas.height);
  for (const r of overlays) assert.ok(x<r.left||x>r.right||y<r.top||y>r.bottom);
  assert.ok(y<420, "focus must be above the open sheet");
});
test("safe rectangle clips offscreen overlays and handles nonzero canvas origins",()=>{
  assert.deepEqual(visibleMapPadding(rect(100,50,600,400),[]),{top:0,right:0,bottom:0,left:0});
  const p=visibleMapPadding(rect(100,50,600,400),[rect(80,0,90,500)],0);
  assert.deepEqual(p,{top:0,right:0,bottom:0,left:70});
  assert.deepEqual(visibleMapPadding(rect(0,0,100,100),[rect(-200,-200,30,30)]),{top:0,right:0,bottom:0,left:0});
});
test("session revoke or manual drag clears any pending focus",()=>{
  const camera=createCameraFocus(), map=mapStub();
  camera.request(tokyo); camera.clear();
  assert.equal(camera.flush(map),false);
  assert.equal(map.calls.length,0);
});
test("real and simulated positions stay distinct, including historical GPS",()=>{
  const physical={...taipei,historical:true};
  assert.deepEqual(currentPosition({mockActive:true,position:tokyo},physical),
    {point:tokyo,simulated:true,historical:false});
  assert.deepEqual(currentPosition({mockActive:false,position:tokyo},physical),
    {point:physical,simulated:false,historical:true});
  assert.equal(currentPosition({mockActive:false,position:tokyo},null),null);
  assert.equal(currentPosition(null,null),null);
});
test("overlap uses metres, handles dateline and rejects invalid points",()=>{
  assert.equal(samePosition(taipei,{lat:taipei.lat+.00001,lon:taipei.lon}),true);
  assert.equal(samePosition(taipei,tokyo),false);
  assert.equal(samePosition({lat:0,lon:179.99999},{lat:0,lon:-179.99999}),true);
  assert.equal(samePosition(null,tokyo),false);
  assert.equal(samePosition({lat:NaN,lon:0},tokyo),false);
});
test("shared dark palette adjusts only Bright paint, not routes, tiles or layout",()=>{
  assert.equal(BRIGHT_STYLE_URL,"https://tiles.openfreemap.org/styles/bright");
  const groups=JSON.parse(readFileSync(new URL("../app/src/main/assets/lan/bright-dark-palette.json",import.meta.url)));
  const seen=new Set();
  for(const g of groups){
    assert.ok(["background-color","fill-color","fill-outline-color","line-color","text-color","text-halo-color"].includes(g.property));
    assert.ok(typeof g.value==="string" || Array.isArray(g.value));
    for(const id of g.layers) {
      assert.ok(!id.startsWith("bee-"));
      const key=id+"|"+g.property;
      assert.ok(!seen.has(key),key);
      seen.add(key);
    }
  }
  for(const required of ["background|background-color","water|fill-color","building|fill-color","park|fill-color","highway-minor|line-color","highway-motorway|line-color","highway-minor-casing|line-color","label_city|text-color","label_city|text-halo-color"])
    assert.ok(seen.has(required),required);
});
