// Optional local Chromium smoke check. Uses only the loopback synthetic server.
import assert from "node:assert/strict";
import {spawn} from "node:child_process";
import {mkdtemp, readFile, rm} from "node:fs/promises";
import {tmpdir} from "node:os";
import {join} from "node:path";
import {installPollCapture} from "./web_poll_capture.mjs";

const chrome = process.env.PIKMINBEE_CHROME || "C:/Program Files/Google/Chrome/Application/chrome.exe";
const port=18766, url="http://127.0.0.1:"+port;
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function until(fn,label,timeout=15000){
  const deadline=Date.now()+timeout;
  while(Date.now()<deadline){
    try { const value=await fn(); if(value)return value; } catch {}
    await delay(150);
  }
  throw new Error("Timed out: "+label);
}
const profile=await mkdtemp(join(tmpdir(),"pikminbee-visual-"));
let preview, browser, socket;
try{
  preview=spawn(process.execPath,["scripts/lan_ui_preview.mjs"],{env:{...process.env,PORT:String(port)},stdio:"ignore"});
  await until(async()=> (await fetch(url)).ok,"synthetic preview");
  browser=spawn(chrome,["--headless=new","--no-first-run","--no-default-browser-check","--disable-extensions",
    "--use-gl=angle","--use-angle=swiftshader","--enable-unsafe-swiftshader",
    "--remote-debugging-port=0","--user-data-dir="+profile,"--window-size=1360,860","about:blank"],{stdio:"ignore"});
  const debugPort=(await until(()=>readFile(join(profile,"DevToolsActivePort"),"utf8"),"Chromium CDP port")).split(/\r?\n/)[0];
  const tabs=await (await fetch("http://127.0.0.1:"+debugPort+"/json/list")).json();
  socket=new WebSocket(tabs.find(t=>t.type==="page").webSocketDebuggerUrl);
  await new Promise((resolve,reject)=>{socket.addEventListener("open",resolve,{once:true});socket.addEventListener("error",reject,{once:true});});
  const pending=new Map();let id=0;
  function call(method,params={}){
    const n=++id;
    return new Promise((resolve,reject)=>{
      pending.set(n,{resolve,reject});
      socket.send(JSON.stringify({id:n,method,params}));
    });
  }
  socket.addEventListener("message",e=>{
    const m=JSON.parse(e.data);
    if(m.id && pending.has(m.id)){
      const p=pending.get(m.id);pending.delete(m.id);
      m.error?p.reject(Error(m.error.message)):p.resolve(m.result);
    }
    if(m.method==="Runtime.exceptionThrown")
      console.error("Browser exception:",m.params.exceptionDetails?.exception?.description||m.params.exceptionDetails?.text);
    if(m.method==="Fetch.requestPaused"){
      const style={version:8,sources:{},layers:[{id:"background",type:"background",paint:{"background-color":"#172127"}}]};
      call("Fetch.fulfillRequest",{requestId:m.params.requestId,responseCode:200,
        responseHeaders:[{name:"Content-Type",value:"application/json"},{name:"Access-Control-Allow-Origin",value:"*"}],
        body:Buffer.from(JSON.stringify(style)).toString("base64")}).catch(()=>{});
    }
  });
  async function evaluate(expression){
    const r=await call("Runtime.evaluate",{expression,returnByValue:true,awaitPromise:true});
    if(r.exceptionDetails)throw Error(r.exceptionDetails.text);
    return r.result.value;
  }
  const session=async data=>{const r=await fetch(url+'/api/preview/session',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)});assert.ok(r.ok);return r.json()};
  const connectionText=()=>evaluate("document.querySelector('#connection').textContent");
  const hasOnlineIndicator=()=>evaluate("document.querySelector('#connection').parentElement.classList.contains('is-online')");
  const indicatorColor=()=>evaluate("getComputedStyle(document.querySelector('.head .stamp .dot')).backgroundColor");
  await call("Page.enable");
  await call("Runtime.enable");
  await call("Fetch.enable",{patterns:[{urlPattern:"https://tiles.openfreemap.org/styles/bright*"}]});
  await call("Page.navigate",{url});
  await until(()=>evaluate("document.readyState==='complete' && !!document.querySelector('#connect')"),"pair UI");
  const waitingIndicator=await indicatorColor();
  assert.notEqual(waitingIndicator,"rgba(0, 0, 0, 0)","waiting indicator is visible");
  // Capture the real map instance through the test browser only; no production hook.
  await evaluate("import('/vendor/maplibre-gl.mjs').then(m=>{const add=m.Map.prototype.addSource;m.Map.prototype.addSource=function(id,source){if(id==='bee-walk'||id==='bee-draft')window.__qaRouteMap=this;return add.call(this,id,source)};return true})");
  const pair=()=>evaluate("document.querySelector('#pin').value='123456';document.querySelector('#connect').click();true");
  await session({pairApproved:false,stateDelayMs:1400});
  await pair();
  await until(async()=>await connectionText()==="待核准","pending phone approval is visible");
  assert.equal(await hasOnlineIndicator(),false);
  await session({pairApproved:true});
  try {
    await until(async()=>await connectionText()==="已核准 · 等待瀏覽器","approved without confirmed browser state");
    assert.equal(await hasOnlineIndicator(),false);
    await until(async()=>await connectionText()==="已連線","confirmed browser state");
    assert.equal(await hasOnlineIndicator(),true);
    assert.notEqual(await indicatorColor(),waitingIndicator,"connected indicator is distinct");
    await session({stateDelayMs:0});
  } catch (error) {
    console.error("Pair UI:",await evaluate("({ready:document.readyState,message:document.querySelector('#pairmessage')?.textContent,buttonDisabled:document.querySelector('#connect')?.disabled})"));
    throw error;
  }
  // Optional idle-poll baseline. This measures only the paired Web network path,
  // not map readiness; the default visual smoke checks remain unchanged.
  // PIKMINBEE_POLL_SAMPLE_SECONDS=300 for a five-minute capture.
  if (process.env.PIKMINBEE_POLL_SAMPLE_SECONDS !== undefined) {
    const seconds=Number(process.env.PIKMINBEE_POLL_SAMPLE_SECONDS);
    assert(Number.isInteger(seconds) && seconds>=10 && seconds<=300,
      "Poll capture duration must be an integer from 10 to 300 seconds");
    await delay(1000); // Allow initial map and pairing requests to settle.
    const start=await evaluate(`(()=>{performance.setResourceTimingBufferSize(1000);performance.clearResourceTimings();
      window.__pollCapture=(${installPollCapture.toString()})();return window.__pollCapture.start})()`);
    await delay(seconds*1000);
    const capture=await evaluate(`(()=>{const sample=window.__pollCapture.snapshot();window.__pollCapture.restore();delete window.__pollCapture;
      const end=${start}+sample.durationMs;return {
      ...sample,visible:!document.hidden,
      entries:performance.getEntriesByType('resource')
        .filter(e=>new URL(e.name).origin===location.origin && new URL(e.name).pathname==='/api/state' && e.startTime>=${start} && e.responseEnd<=end)
        .map(e=>({startMs:e.startTime-${start},durationMs:e.duration,status:e.responseStatus,bodyBytes:e.decodedBodySize,transferBytes:e.transferSize}))
    }})()`);
    const sorted=capture.entries.map(e=>e.durationMs).sort((a,b)=>a-b);
    const percentile=p=>sorted.length?sorted[Math.ceil(p*sorted.length)-1]:null;
    const attempts=capture.attempts;
    const jsonTimes=attempts.filter(a=>a.jsonOutcome==="ok").map(a=>a.jsonEndMs-a.jsonStartMs).sort((a,b)=>a-b);
    const count=predicate=>attempts.filter(predicate).length;
    const attemptSummary={
      started:attempts.length,http:count(a=>a.fetchOutcome==="http"),
      httpNon2xx:count(a=>a.fetchOutcome==="http" && (a.status<200 || a.status>=300)),
      transportErrors:count(a=>a.fetchOutcome==="transport_error"),cancelled:count(a=>a.fetchOutcome==="cancelled"),
      fetchPending:count(a=>a.fetchOutcome==="pending"),jsonOk:jsonTimes.length,
      jsonErrors:count(a=>a.jsonOutcome==="error"),jsonPending:count(a=>a.jsonOutcome==="pending"),
      jsonNotStarted:count(a=>a.jsonOutcome==="not_started"),
      jsonReadAndParseP50Ms:jsonTimes.length?jsonTimes[Math.ceil(jsonTimes.length*0.5)-1]:null,
      jsonReadAndParseP95Ms:jsonTimes.length?jsonTimes[Math.ceil(jsonTimes.length*0.95)-1]:null
    };
    console.log("POLL_BASELINE "+JSON.stringify({
      scenario:"loopback synthetic idle Web, headless Chromium, no phone",
      durationMs:capture.durationMs,polls:capture.entries.length,
      bodyBytes:capture.entries.reduce((n,e)=>n+e.bodyBytes,0),
      transferBytes:capture.entries.reduce((n,e)=>n+e.transferBytes,0),
      sampleScope:"resource timing for completed transfers; separate controller fetch attempts and Response.json read+parse timing",
      attemptSummary,attempts,
      p50Ms:percentile(0.5),p95Ms:percentile(0.95),entries:capture.entries
    }));
    assert(capture.visible,"Capture must end in a visible page");
    assert(capture.entries.length>0,"No completed state polls captured");
    assert(capture.entries.every(e=>e.status===200 && e.bodyBytes>0),
      "Idle synthetic poll must return a nonempty successful response");
    assert(attempts.length>=capture.entries.length,"Fetch instrumentation must cover state resource entries");
    assert.equal(attemptSummary.httpNon2xx+attemptSummary.transportErrors+attemptSummary.cancelled+attemptSummary.jsonErrors,0,
      "Idle synthetic poll must not encounter HTTP, transport or JSON failures");
  } else {
  await evaluate("document.querySelector('#mode-route').click();true");
  try {
    await until(()=>evaluate("!!document.querySelector('.ordinal-pin[aria-label=\"路點 2\"]')"),"real MapLibre route marker",20000);
  } catch (error) {
    // Keep the original visual gate and expose enough synthetic UI state to diagnose it.
    console.error("Map UI:",await evaluate("({status:document.querySelector('#map-status')?.dataset.state,message:document.querySelector('#map-warning-text')?.textContent,markerCount:document.querySelectorAll('.ordinal-pin').length,canvasCount:document.querySelectorAll('#map canvas').length,paired:document.body.classList.contains('remote-active')})"));
    throw error;
  }
  // Actual coordinate input in the packaged UI. Selection is explicit, and no
  // phone or external geocoding endpoint is involved.
  const paste=async text=>{
    await until(()=>evaluate("!document.querySelector('#set-origin').disabled"),"previous route edit settled");
    await evaluate("(()=>{const field=document.querySelector('#coordinate');field.value="+JSON.stringify(text)+";field.dispatchEvent(new Event('input',{bubbles:true}));return field.value})()");
  };
  const dms="25°01′58.8″N 121°33′55.44″E";
  await paste(dms);
  assert.equal(await evaluate("document.querySelector('#coordinate').value"),dms);
  await evaluate("document.querySelector('#set-origin').click();true");
  await until(()=>evaluate("document.querySelector('#coordinate').value==='25.033000, 121.565400'"),"DMS input normalisation");
  await paste("33°30′S 70°40′W");
  await evaluate("document.querySelector('#set-origin').click();true");
  await until(()=>evaluate("document.querySelector('#coordinate').value==='-33.500000, -70.666667'"),"DDM input normalisation");
  await paste("25°60′N 121°0′E");
  await evaluate("document.querySelector('#set-origin').click();true");
  await until(()=>evaluate("document.querySelector('#message').textContent.includes('經緯度格式或範圍無效')"),"invalid angular input rejected");
  await paste("0, 0");
  await evaluate("document.querySelector('#set-origin').click();true");
  await until(()=>evaluate("document.querySelector('#coordinate').value==='0.000000, 0.000000' && document.querySelector('#external-map').href.includes('/0.00000/0.00000')"),"zero coordinate remains valid");
  await until(()=>evaluate("!document.querySelector('#set-origin').disabled && document.querySelector('#originlabel').textContent.includes('0.000000, 0.000000')"),"zero origin edit settled before opening marker popup");
  console.log("Coordinate input: DD/DMS/DDM paste, explicit confirmation and invalid input verified in Chromium.");
  await evaluate("document.querySelector('.ordinal-pin[aria-label=\"路點 2\"]').click();true");
  await until(()=>evaluate("!!document.querySelector('.maplibregl-popup-content')"),"route popup");
  const popupStyle=()=>evaluate("(()=>{const c=document.querySelector('.maplibregl-popup-content'), p=c.parentElement, t=p.querySelector('.maplibregl-popup-tip'), b=c.querySelector('.maplibregl-popup-close-button');return {text:c.textContent,bg:getComputedStyle(c).backgroundColor,fg:getComputedStyle(c).color,tip:[getComputedStyle(t).borderTopColor,getComputedStyle(t).borderBottomColor,getComputedStyle(t).borderLeftColor,getComputedStyle(t).borderRightColor],close:getComputedStyle(b).color,closeHeight:b.getBoundingClientRect().height}})()");
  async function choose(theme){
    await evaluate("(()=>{const s=document.querySelector('#web-appearance');s.value="+JSON.stringify(theme)+";s.dispatchEvent(new Event('change'));return true})()");
  }
  // Audit effective CSS tokens in both themes, including translucent soft panels.
  async function auditTheme(theme) {
    await choose(theme);
    const values=await evaluate(`(() => {
      const s=getComputedStyle(document.documentElement);
      const tokens=Object.fromEntries(["bg","surface","soft","text","sub","subtle"].map(n=>[n,s.getPropertyValue("--"+n).trim()]));
      const stroke=["#mode-teleport svg","#mode-route svg","#mode-settings svg","#map-context-copy svg"].map(selector=>parseFloat(getComputedStyle(document.querySelector(selector)).strokeWidth));
      return {tokens,stroke};
    })()`);
    const rgb=hex=>[1,3,5].map(i=>parseInt(hex.slice(i,i+2),16));
    const lum=arr=>arr.map(v=>v/255).map(v=>v<=.04045?v/12.92:((v+.055)/1.055)**2.4).reduce((s,v,i)=>s+v*[.2126,.7152,.0722][i],0);
    const ratio=(a,b)=>(Math.max(lum(a),lum(b))+.05)/(Math.min(lum(a),lum(b))+.05);
    const t=values.tokens, soft=t.soft.slice(5,-1).split(",").map(Number);
    const plain=[rgb(t.bg),rgb(t.surface)];
    const backgrounds=[...plain,...plain.map(b=>b.map((v,i)=>soft[i]*soft[3]+v*(1-soft[3])))];
    for(const role of ["text","sub","subtle"])
      for(const bg of backgrounds) assert.ok(ratio(rgb(t[role]),bg)>=4.5,theme+" "+role+" contrast");
    for(const stroke of values.stroke) assert.equal(stroke,1.9,theme+" consistent icon stroke");
  }
  await auditTheme("dark");const dark=await popupStyle();
  await auditTheme("light");const light=await popupStyle();
  assert.ok(dark.text.includes("路點 2") && light.text.includes("路點 2"));
  assert.equal(dark.bg,"rgb(28, 43, 52)");assert.equal(dark.fg,"rgb(234, 242, 242)");
  assert.equal(light.bg,"rgb(255, 255, 255)");assert.equal(light.fg,"rgb(32, 49, 58)");
  for(const p of [dark,light]){assert.ok(p.tip.includes(p.bg));assert.equal(p.close,p.fg);assert.equal(p.closeHeight,30);}
  await evaluate("document.querySelector('.maplibregl-popup-close-button').click();true");
  // Settings is a small Web-only panel: no dead phone-only categories.
  const mapBounds=()=>evaluate("(()=>{const r=document.querySelector('#map').getBoundingClientRect();return [r.x,r.y,r.width,r.height]})()");
  const mapBeforeSettings=await mapBounds();
  await evaluate("document.querySelector('#mode-settings').click();true");
  await until(()=>evaluate("document.body.dataset.mode==='settings' && !document.querySelector('#web-settings').classList.contains('hidden')"),"compact settings open");
  assert.equal(await evaluate("document.querySelectorAll('#web-settings [data-web-theme-option]').length"),3);
  assert.equal(await evaluate("document.querySelectorAll('#web-settings .settings-group').length"),0);
  await evaluate("document.querySelector('[data-web-theme-option=dark]').click();true");
  assert.ok(await evaluate("document.documentElement.dataset.webTheme==='dark' && document.querySelector('[data-web-theme-option=dark]').getAttribute('aria-pressed')==='true' && localStorage.getItem('pikminbee-web-theme')==='dark'"));
  await evaluate("document.querySelector('[data-web-theme-option=light]').click();true");
  assert.deepEqual(await mapBounds(),mapBeforeSettings);
  await evaluate("document.querySelector('#web-settings-close').click();true");
  await until(()=>evaluate("document.body.dataset.mode==='route' && document.querySelector('#web-settings').classList.contains('hidden')"),"return to original route mode");
  assert.deepEqual(await mapBounds(),mapBeforeSettings);
  console.log("Compact Web settings: three theme actions, persistence and unchanged map canvas verified.");
  // Deliver one short-lived historical fix, then hold further polls until the UI expires it.
  await evaluate(`(() => {
    const original = window.fetch;
    let delivered = false, release;
    const gate = new Promise(resolve => { release = resolve; });
    window.fetch = async (...args) => {
      if (new URL(args[0], location.href).pathname !== "/api/state") return original(...args);
      if (delivered) { await gate; return original(...args); }
      const response = await original(...args), state = await response.json();
      delivered = true;
      state.realLocationSharingApproved = true;
      state.realGpsState = "mock";
      state.realPosition = {lat:25.02123,lon:121.43123,historical:true,
        capturedAtMillis:Date.now()-1798000,expiresAtMillis:Date.now()+2000};
      return Response.json(state);
    };
    window.finishSnapshotFixture = () => { window.fetch = original; release(); };
    return true;
  })()`);
  const physicalVisible = () => evaluate("!!document.querySelector('.position-dot.real') && document.querySelector('#real-location-status').textContent.includes('25.021230')");
  try {
    await until(physicalVisible,"historical marker and coordinate visible");
    await until(()=>evaluate("!document.querySelector('.position-dot.real') && !document.querySelector('#real-location-status').textContent.includes('25.021230')"),"historical marker and coordinate expire with no new state");
  } finally { await evaluate("window.finishSnapshotFixture();true"); }
  // Real pointer input against the isolated synthetic server. No phone commands.
  const fixtureState=()=>fetch(url+"/api/state").then(r=>r.json());
  await until(()=>evaluate("document.querySelectorAll('#route-order .stop-grip').length===3"),"three editable waypoints");
  const oldDraft=await fixtureState();
  await evaluate("document.querySelector('#route-order').scrollIntoView({block:'center'});document.querySelector('#route-order').scrollTop=0;true");
  const bounds=await evaluate("(()=>{const handles=[...document.querySelectorAll('#route-order .stop-grip')];return handles.map(h=>{const r=h.getBoundingClientRect();return {x:r.x+r.width/2,y:r.y+r.height/2}})})()");
  assert.equal(bounds.length,3);
  await evaluate(`document.querySelector('#route-order').addEventListener('pointerdown',event=>{
    window.__qaWaypointPointer=event.pointerId;
  },{once:true});true`);
  await call("Input.dispatchMouseEvent",{type:"mouseMoved",x:bounds[0].x,y:bounds[0].y});
  await call("Input.dispatchMouseEvent",{type:"mousePressed",x:bounds[0].x,y:bounds[0].y,button:"left",buttons:1,clickCount:1});
  await until(()=>evaluate("!!document.querySelector('.stop-dragging')"),"pointer capture on drag grip");
  const dragScanCounts=await evaluate(`(async()=>{
    const list=document.querySelector("#route-order");
    const original=Element.prototype.getBoundingClientRect;
    let reads=0;
    Element.prototype.getBoundingClientRect=function(){
      if(this.matches(".stop-item[data-index]"))reads++;
      return original.call(this);
    };
    try {
      for(let i=0;i<24;i++)list.dispatchEvent(new PointerEvent("pointermove",{
        bubbles:true,pointerId:window.__qaWaypointPointer,clientY:${bounds[0].y}+(i%2?0:1),buttons:1
      }));
      const beforeFrame=reads;
      await new Promise(resolve=>requestAnimationFrame(resolve));
      return {beforeFrame,throughFrame:reads};
    } finally {Element.prototype.getBoundingClientRect=original}
  })()`);
  assert.deepEqual(dragScanCounts,{beforeFrame:0,throughFrame:bounds.length},
    "a burst of input measures each row once at the next frame");
  console.log("Waypoint positions read for 24 pointer events:",dragScanCounts);
  await call("Input.dispatchMouseEvent",{type:"mouseMoved",x:bounds[2].x,y:bounds[2].y,button:"left",buttons:1});
  await until(()=>evaluate("[...document.querySelectorAll('#route-order .stop-item[data-index]')].at(-1).dataset.index==='0'"),"live multi-row reorder");
  assert.equal((await fixtureState()).routeRevision,oldDraft.routeRevision,"no request until pointer release");
  await call("Input.dispatchMouseEvent",{type:"mouseReleased",x:bounds[1].x,y:bounds[1].y,button:"left",buttons:0,clickCount:1});
  const moved=[oldDraft.routeStops[1],oldDraft.routeStops[0],oldDraft.routeStops[2]];
  await until(async()=>JSON.stringify((await fixtureState()).routeStops)===JSON.stringify(moved),"atomic drag commit uses final release position");
  assert.equal((await fixtureState()).routeRevision,oldDraft.routeRevision+1);
  await until(()=>evaluate("document.querySelectorAll('#route-order .stop-grip').length===3"),"confirmed rows after drag");
  const stale=await fetch(url+"/api/points/reorder",{method:"POST",headers:{"Content-Type":"application/json"},
    body:JSON.stringify({mode:"ROUTE",from:0,to:2,expectedRevision:oldDraft.routeRevision})});
  assert.equal(stale.status,409);
  assert.deepEqual((await fixtureState()).routeStops,moved);
  await evaluate("window.confirm=()=>false;document.querySelector('#clear').click();true");
  assert.deepEqual((await fixtureState()).routeStops,moved,"cancelled clear must not change draft");
  await evaluate("document.querySelector('#route-order .stop-grip').dispatchEvent(new KeyboardEvent('keydown',{key:'ArrowDown',bubbles:true}));true");
  const keyboardMoved=[moved[1],moved[0],moved[2]];
  await until(async()=>JSON.stringify((await fixtureState()).routeStops)===JSON.stringify(keyboardMoved),"keyboard reorder");
  console.log("Route editing: pointer drag across multiple rows, one commit, stale revision rejection, cancelled clear and accessible keyboard reorder verified.");
  const reverseApi=expectedRevision=>fetch(url+"/api/points/reverse",{method:"POST",
    headers:{"Content-Type":"application/json"},body:JSON.stringify({mode:"ROUTE",expectedRevision})});
  const reverseEnabled=()=>evaluate("!document.querySelector('#reverse-route').disabled");
  const reverseUndoVisible=()=>evaluate("!document.querySelector('#route-reverse-feedback').classList.contains('hidden')");
  await until(reverseEnabled,"reversal action becomes available");
  const beforeReverse=await fixtureState();
  await evaluate("document.querySelector('#reverse-route').click();true");
  await until(reverseUndoVisible,"reversal confirmed and undo available");
  const reversed=await fixtureState();
  assert.equal(reversed.routeRevision,beforeReverse.routeRevision+1);
  assert.deepEqual([reversed.origin,...reversed.routeStops],[beforeReverse.origin,...beforeReverse.routeStops].reverse());
  assert.deepEqual(reversed.position,beforeReverse.position);
  assert.equal(reversed.phase,beforeReverse.phase);
  assert.equal((await reverseApi(beforeReverse.routeRevision)).status,409);
  await call("Emulation.setDeviceMetricsOverride",{width:320,height:720,deviceScaleFactor:1,mobile:true});
  await evaluate("const reverseSheet=document.querySelector('#sheet-handle');if(reverseSheet.getAttribute('aria-expanded')==='false')reverseSheet.click();true");
  await until(()=>evaluate("document.querySelector('#reverse-route').getBoundingClientRect().width>0"),"mobile route sheet open");
  assert.ok(await evaluate(`(()=>{
    const reverse=document.querySelector("#reverse-route");
    const save=document.querySelector("#save-route");
    const bounds=reverse.getBoundingClientRect();
    return bounds.width>=48 && bounds.height>=48 && bounds.top===save.getBoundingClientRect().top &&
      getComputedStyle(reverse.querySelector("span")).display==="none";
  })()`),"mobile header fits both action icons on one row with undo available");
  await evaluate("document.querySelector('#undo-route-reversal').click();true");
  await until(async()=>!(await reverseUndoVisible()) &&
    (await fixtureState()).routeRevision===beforeReverse.routeRevision+2,"reversal undo committed");
  const restored=await fixtureState();
  assert.deepEqual([restored.origin,...restored.routeStops],[beforeReverse.origin,...beforeReverse.routeStops]);
  await call("Emulation.clearDeviceMetricsOverride");
  for (const loop of [true,false]) {
    await until(()=>evaluate("!document.querySelector('#loop').disabled"),"route options enabled");
    await evaluate(`document.querySelector('#loop').value='${loop}';document.querySelector('#loop').dispatchEvent(new Event('change'));true`);
    await until(async()=> (await fixtureState()).routeLoop===loop,"loop option updated");
    if(!loop) break;
    await until(reverseEnabled,"loop reversal enabled");
    await evaluate("document.querySelector('#reverse-route').click();true");
    await until(reverseUndoVisible,"loop reversal confirmed");
    const loopReversed=await fixtureState();
    assert.deepEqual(loopReversed.origin,restored.origin);
    assert.deepEqual(loopReversed.routeStops,restored.routeStops.slice().reverse());
    await evaluate("document.querySelector('#undo-route-reversal').click();true");
    await until(async()=>!(await reverseUndoVisible()) &&
      JSON.stringify((await fixtureState()).routeStops)===JSON.stringify(restored.routeStops),"loop reversal undone");
  }
  console.log("Route reversal: endpoints, loop anchor, undo, stale revision rejection and compact action layout verified.");
  const beforePromotion=await fixtureState();
  const originButtonReady=()=>evaluate("!document.querySelector('#promote-first-origin').disabled && document.querySelectorAll('#route-order .stop-grip').length===3");
  await until(originButtonReady,"promote first origin available");
  await evaluate("window.confirm=()=>false;document.querySelector('#promote-first-origin').click();true");
  assert.deepEqual((await fixtureState()).routeStops,beforePromotion.routeStops,"cancelled origin conversion does not edit the draft");
  await evaluate("document.querySelector('.ordinal-pin[aria-label=\\\"路點 1\\\"]').click();true");
  await until(()=>evaluate("!!document.querySelector('.waypoint-promote-origin')"),"first waypoint popup conversion action");
  await evaluate("window.confirm=()=>true;document.querySelector('.waypoint-promote-origin').click();true");
  await until(async()=> (await fixtureState()).routeRevision===beforePromotion.routeRevision+1,"atomic first point conversion");
  const converted=await fixtureState();
  assert.deepEqual(converted.origin,beforePromotion.routeStops[0]);
  assert.deepEqual(converted.routeStops,beforePromotion.routeStops.slice(1));
  assert.deepEqual(converted.position,beforePromotion.position,"draft edit does not change device position");
  assert.equal(converted.phase,beforePromotion.phase,"draft edit never starts the route");
  assert.deepEqual(converted.previews,{});
  await until(()=>evaluate("document.querySelectorAll('#route-order .stop-grip').length===2"),"remaining waypoints renumbered");
  const stalePromotion=await fetch(url+"/api/points/promote-origin",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({mode:"ROUTE",index:0,expectedRevision:beforePromotion.routeRevision})});
  assert.equal(stalePromotion.status,409);
  assert.deepEqual((await fixtureState()).routeStops,converted.routeStops);
  console.log("First waypoint origin conversion: popup and panel action, cancellation, one revision, renumbering, stale rejection, no location mutation verified.");
  await evaluate("document.querySelector('#show-saved').click();true");
  await until(()=>evaluate("document.querySelectorAll('.saved-country-flag').length===2 && [...document.querySelectorAll('.saved-country-flag')].every(i=>i.complete&&i.naturalWidth>0)"),"two decoded local flags");
  const saved=await evaluate("({flags:[...document.querySelectorAll('.saved-country-flag')].map(i=>[new URL(i.src).pathname,i.naturalWidth]),clocks:[...document.querySelectorAll('.saved-clock')].map(i=>i.textContent)})");
  assert.deepEqual(saved.flags.map(a=>a[0]).sort(),["/flags/jp.png","/flags/tw.png"]);
  assert.equal(saved.clocks.filter(c=>/^(?:\d{4}\/)?\d{2}\/\d{2} \d{2}:\d{2}$/.test(c)).length,2);
  assert.ok(saved.clocks.includes("—/— —:—"));
  assert.ok(saved.clocks.every(c=>!c.includes("時差")));
  // Compare actual browser text-node mutations using synthetic, detached clocks.
  const clockMutations=await evaluate(`(async()=>{
    const {destinationTime,refreshDestinationClocks}=await import('/map-ui-policy.mjs');
    const first=new Date('2026-11-22T12:00:00Z');
    const zones=['Asia/Taipei','Asia/Tokyo','America/New_York','Europe/London','UTC'];
    function sample(optimized) {
      const host=document.createElement('div');
      for(let i=0;i<500;i++){
        const clock=document.createElement('span');
        clock.dataset.timeZone=zones[i%zones.length];
        clock.textContent=destinationTime(clock.dataset.timeZone,first);
        host.append(clock);
      }
      const observer=new MutationObserver(()=>{});
      observer.observe(host,{subtree:true,childList:true,characterData:true});
      const refresh=date=>{
        if(optimized) refreshDestinationClocks(host.children,date);
        else for(const clock of host.children) clock.textContent=destinationTime(clock.dataset.timeZone,date);
      };
      for(let i=0;i<30;i++)refresh(new Date(+first+i*2000));
      const unchanged=observer.takeRecords().length;
      refresh(new Date(+first+60000));
      const changed=observer.takeRecords().length;
      observer.disconnect();
      return {unchanged,changed,texts:[...host.children].map(c=>c.textContent)};
    }
    return {baseline:sample(false),optimized:sample(true)};
  })()`);
  assert.equal(clockMutations.baseline.unchanged,15000);
  assert.equal(clockMutations.optimized.unchanged,0);
  assert.equal(clockMutations.optimized.changed,500);
  assert.deepEqual(clockMutations.optimized.texts,clockMutations.baseline.texts);
  console.log("Saved clock DOM mutations: 15000 -> 0 unchanged polls, 500/500 minute changes preserved.");
  const cardLayout=()=>evaluate("(()=>{const list=document.querySelector('#saved-list');return {width:list.clientWidth,scrollWidth:list.scrollWidth,cards:[...list.querySelectorAll('.saved-place-card')].map(c=>{const top=c.querySelector('.saved-place-top').getBoundingClientRect(),clock=c.querySelector('.saved-clock-row').getBoundingClientRect(),coord=c.querySelector('.saved-place-coordinate').getBoundingClientRect(),more=c.querySelector('.saved-place-more').getBoundingClientRect();return {text:c.querySelector('.saved-place-select').innerText,clockInside:clock.right<=top.right+1,coordinateBelow:coord.top>=top.bottom-1,menuSize:more.height,hidden:c.querySelector('.saved-place-actions').classList.contains('hidden')}})}})()");
  const desktopCards=await cardLayout();
  assert.equal(desktopCards.cards.length,3);
  assert.ok(desktopCards.cards.every(c=>c.clockInside&&c.coordinateBelow&&c.hidden&&c.menuSize>=40&&!c.text.includes("收藏於")));
  const sortLabelVisible=()=>evaluate("getComputedStyle(document.querySelector('.saved-sort-label')).display!=='none'");
  assert.equal(await sortLabelVisible(),true);
  await call("Emulation.setDeviceMetricsOverride",{width:320,height:720,deviceScaleFactor:1,mobile:true});
  await delay(300);
  const mobileCards=await cardLayout();
  assert.equal(mobileCards.cards.length,3);
  assert.ok(mobileCards.scrollWidth<=mobileCards.width+1,"saved list does not overflow at 320px");
  assert.ok(mobileCards.cards.every(c=>c.clockInside&&c.coordinateBelow&&c.hidden));
  assert.equal(await sortLabelVisible(),false);
  const sortFits=await evaluate(`(()=>{
    const input=document.querySelector("#saved-search").getBoundingClientRect();
    const sort=document.querySelector("#saved-sort summary").getBoundingClientRect();
    return sort.width>=44 && sort.height>=44 && sort.left>=input.right && sort.top<input.bottom && sort.right<=innerWidth;
  })()`);
  assert.ok(sortFits,"compact sort stays beside the search with a 44px target");
  const sortBy=key=>evaluate(`document.querySelector('#saved-sort summary').click();document.querySelector('#saved-sort [data-sort="${key}"]').click();true`);
  const currentSort=()=>evaluate("document.querySelector('#saved-sort [aria-pressed=true]').dataset.sort");
  const placeNames=()=>evaluate("[...document.querySelectorAll('.saved-place-name')].map(n=>n.textContent)");
  const searchSaved=query=>evaluate(`document.querySelector('#saved-search').value=${JSON.stringify(query)};document.querySelector('#saved-search').dispatchEvent(new Event('input'));true`);
  const defaultPlaces=await placeNames();
  const recordsBeforeSort=await (await fetch(url+"/api/saved")).json();
  assert.equal(await currentSort(),"newest");
  await sortBy("name");
  const byPlaceName=["台北（合成資料）","東京車站（合成資料）","舊收藏（合成資料）"];
  assert.deepEqual(await placeNames(),byPlaceName);
  assert.equal(await currentSort(),"name");
  await searchSaved("東京");
  assert.deepEqual(await placeNames(),[byPlaceName[1]]);
  await searchSaved("");
  const toggleCountryGroups=()=>evaluate("document.querySelector('#saved-sort summary').click();document.querySelector('#saved-group-country').click();true");
  const countryHeadings=()=>evaluate("[...document.querySelectorAll('.saved-country-heading')].map(n=>n.textContent)");
  await toggleCountryGroups();
  assert.deepEqual(await countryHeadings(),["台灣","日本","未知國家或地區"]);
  assert.deepEqual(await placeNames(),byPlaceName,"country grouping retains the selected per-group order");
  await searchSaved("東京");
  assert.deepEqual(await countryHeadings(),["日本"]);
  assert.deepEqual(await placeNames(),[byPlaceName[1]]);
  await searchSaved("");
  await evaluate("document.querySelector('#saved-tab-routes').click();true");
  assert.equal(await currentSort(),"existing");
  assert.equal(await evaluate("document.querySelector('#saved-group-country').classList.contains('hidden')"),true);
  await evaluate("document.querySelector('#saved-tab-places').click();true");
  assert.deepEqual(await countryHeadings(),["台灣","日本","未知國家或地區"]);
  await toggleCountryGroups();
  assert.deepEqual(await countryHeadings(),[]);
  await evaluate("document.querySelector('#saved-tab-routes').click();true");
  await call("Emulation.setDeviceMetricsOverride",{width:568,height:320,deviceScaleFactor:1,mobile:true});
  await evaluate("document.querySelector('#saved-sort summary').click();true");
  const landscapeSortTarget=()=>evaluate(`(()=>{
    const menu=document.querySelector(".saved-sort-options");
    const option=menu.querySelector('[data-sort="name"]');
    if (!menu.style.maxHeight || menu.clientHeight < menu.scrollHeight) return false;
    const box=option.getBoundingClientRect();
    return option.contains(document.elementFromPoint(box.left+box.width/2,box.top+box.height/2));
  })()`);
  await until(landscapeSortTarget,"last sort option stays reachable in a short landscape window");
  await evaluate("document.querySelector('#saved-sort [data-sort=name]').click();true");
  assert.equal(await currentSort(),"name");
  await sortBy("existing");
  await call("Emulation.setDeviceMetricsOverride",{width:320,height:720,deviceScaleFactor:1,mobile:true});
  await evaluate("document.querySelector('#saved-tab-places').click();true");
  assert.equal(await currentSort(),"name");
  assert.deepEqual(await placeNames(),byPlaceName);
  await sortBy("newest");
  assert.deepEqual(await placeNames(),defaultPlaces);
  const recordsAfterSort=await (await fetch(url+"/api/saved")).json();
  assert.deepEqual(recordsAfterSort.places,recordsBeforeSort.places);
  const clickSaved=id=>evaluate(`document.getElementById(${JSON.stringify(id)}).click();true`);
  await clickSaved("saved-help-toggle");
  await clickSaved("saved-manage");
  await evaluate("document.querySelector('#saved-batch-list input').click();true");
  await clickSaved("saved-batch-category");
  await evaluate("(()=>{const input=document.querySelector('#saved-batch-name');input.value='測試分類';input.dispatchEvent(new Event('input'));return true})()");
  await clickSaved("saved-batch-apply");
  await until(()=>evaluate("!document.querySelector('#saved-batch-dialog').open && document.querySelector('#saved-categories').textContent.includes('測試分類')"),"save synthetic category");
  await evaluate("[...document.querySelectorAll('#saved-categories button')].find(b=>b.textContent==='測試分類').click();true");
  assert.deepEqual(await placeNames(),[defaultPlaces[0]]);
  await evaluate("[...document.querySelectorAll('#saved-categories button')].find(b=>b.textContent==='所有分類').click();true");
  assert.deepEqual(await placeNames(),defaultPlaces);
  await evaluate(`(()=>{const input=document.querySelector("#saved-backup-file");
    const transfer=new DataTransfer();transfer.items.add(new File([new Uint8Array(4250)],"synthetic.pikminbee"));
    input.files=transfer.files;input.dispatchEvent(new Event("change"));return true})()`);
  await until(()=>evaluate("document.querySelector('#saved-backup-title').textContent==='收藏匯入預覽' && !document.querySelector('#saved-backup-apply').disabled"),"preview synthetic library backup");
  assert.deepEqual(await placeNames(),defaultPlaces,"preview alone does not import");
  await clickSaved("saved-backup-apply");
  await until(()=>evaluate("!document.querySelector('#saved-backup-dialog').open && document.querySelector('#saved-categories').textContent.includes('備份分類')"),"confirm synthetic library import");
  await evaluate("[...document.querySelectorAll('#saved-categories button')].find(b=>b.textContent==='備份分類').click();true");
  await clickSaved("saved-manage");
  await evaluate("document.querySelector('#saved-batch-list input').click();true");
  await clickSaved("saved-batch-delete");
  await clickSaved("saved-batch-back");
  assert.deepEqual(await placeNames(),["備份帶入的合成收藏"],"back from delete leaves records intact");
  await clickSaved("saved-batch-delete");
  await clickSaved("saved-batch-apply");
  await until(async()=>JSON.stringify(await placeNames())===JSON.stringify(defaultPlaces),"confirm synthetic batch deletion");
  await clickSaved("saved-help-toggle");
  console.log("Saved library: category filter, multi-chunk restore preview and confirmed bulk deletion verified.");
  await evaluate("document.querySelector('.saved-place-more').click();true");
  assert.ok(await evaluate("document.querySelector('#saved-dialog').open && !document.querySelector('.saved-place-actions').classList.contains('hidden') && document.querySelector('.saved-place-actions').innerText.includes('複製座標')"));
  // Exercise menu actions against synthetic records only. Clipboard and dialogs
  // are stubbed inside this temporary test browser, not on the user's desktop.
  await evaluate("Object.defineProperty(navigator,'clipboard',{configurable:true,value:{writeText:async value=>{window.__copied=value}}});[...document.querySelectorAll('.saved-place-actions:not(.hidden) button')].find(b=>b.textContent==='複製座標').click();true");
  await until(()=>evaluate("window.__copied==='35.681236, 139.767125'"),"copy synthetic coordinate");
  await evaluate("window.prompt=()=> '重新命名的合成收藏';[...document.querySelectorAll('.saved-place-actions:not(.hidden) button')].find(b=>b.textContent==='改名').click();true");
  await until(()=>evaluate("[...document.querySelectorAll('.saved-place-name')].some(n=>n.textContent==='重新命名的合成收藏')"),"rename synthetic record");
  await evaluate("window.prompt=()=> '東京車站（合成資料）';[...document.querySelectorAll('.saved-place-actions:not(.hidden) button')].find(b=>b.textContent==='改名').click();true");
  await until(()=>evaluate("[...document.querySelectorAll('.saved-place-name')].some(n=>n.textContent.includes('東京車站'))"),"restore synthetic name");
  await evaluate("window.confirm=()=>true;[...document.querySelectorAll('.saved-place-card')].find(c=>c.innerText.includes('舊收藏（合成資料）')).querySelector('.saved-place-more').click();[...document.querySelectorAll('.saved-place-actions:not(.hidden) button')].find(b=>b.textContent==='刪除').click();true");
  await until(()=>evaluate("document.querySelectorAll('.saved-place-card').length===2"),"delete synthetic record");
  await evaluate("document.querySelector('#saved-tab-routes').click();true");
  assert.ok(await evaluate("document.querySelector('#saved-tab-routes').getAttribute('aria-pressed')==='true' && document.querySelectorAll('.saved-place-card').length===0"));
  await evaluate("document.querySelector('#saved-tab-places').click();document.querySelector('#saved-search').value='台灣';document.querySelector('#saved-search').dispatchEvent(new Event('input'));true");
  assert.equal(await evaluate("document.querySelectorAll('.saved-place-card').length"),1);
  await evaluate("document.querySelector('#saved-search').value='';document.querySelector('#saved-search').dispatchEvent(new Event('input'));true");
  await evaluate("[...document.querySelectorAll('.saved-place-select')].find(b=>b.textContent.includes('東京車站')).click();true");
  await until(()=>evaluate("!document.querySelector('#saved-dialog').open && document.querySelector('#coordinate').value==='35.681236, 139.767125' && document.querySelector('#message').textContent.includes('沒有自動瞬移')"),"favourite selection without teleport");
  await evaluate("const handle=document.querySelector('#sheet-handle');if(handle.getAttribute('aria-expanded')==='false')handle.click();true");
  await until(()=>evaluate("document.querySelector('#coordinate').getBoundingClientRect().width>0"),"expanded coordinate entry");
  const cleared=await evaluate(`(()=>{
    const field=document.querySelector("#coordinate");
    const clear=document.querySelector("#clear-coordinate");
    const bounds=clear.getBoundingClientRect();
    const fits=bounds.width>=48 && bounds.top===field.getBoundingClientRect().top;
    const fetchBefore=window.fetch;
    const mutations=[];
    window.fetch=(path,options)=>{if(options?.method==="POST")mutations.push(String(path));return fetchBefore(path,options)};
    try {
      const available=!clear.disabled;
      clear.click();
      const empty=!field.value && clear.disabled && document.activeElement===field;
      const selectionReset=document.querySelector("#selected").textContent.includes("尚未選取位置");
      field.value="25.03, 121.56";
      field.dispatchEvent(new Event("input",{bubbles:true}));
      const manualEntry=!clear.disabled;
      clear.click();
      return {fits,available,empty,selectionReset,manualEntry,mutations};
    } finally {window.fetch=fetchBefore}
  })()`);
  assert.deepEqual(cleared,{fits:true,available:true,empty:true,selectionReset:true,manualEntry:true,mutations:[]});
  await call("Emulation.clearDeviceMetricsOverride");
  await evaluate("document.querySelector('#mode-route').click();true");
  console.log(JSON.stringify({desktopCards,mobileCards,cardInteractions:"menu, tabs, metadata search, explicit map selection"},null,2));
  // Inspect the actual GeoJSON source data rendered by packaged MapLibre.
  const origin=[121.5654,25.033], a=[121.5654,25.043], b=[121.5754,25.033];
  const coords=async()=>evaluate("(async()=>{const m=window.__qaRouteMap;if(!m)return null;const road=m.getSource('bee-walk'),draft=m.getSource('bee-draft');if(!road||!draft)return null;const points=async s=>(await s.getData()).features[0]?.geometry.coordinates||[];return {road:await points(road),draft:await points(draft)}})()");
  const verifyLayers=async(scenario,road,draft)=>{
    const response=await fetch(url+"/api/preview/route-state",{method:"POST",
      headers:{"Content-Type":"application/json"},body:JSON.stringify({scenario})});
    assert.ok(response.ok);
    await until(async()=>JSON.stringify(await coords())===JSON.stringify({road,draft}),
      "route layers "+scenario);
    return {scenario,road,draft};
  };
  const routeLayers=[];
  routeLayers.push(await verifyLayers("active",[origin,a],[]));
  await until(()=>evaluate("document.querySelector('#reverse-route').disabled"),"reversal locked during active route");
  assert.equal((await reverseApi((await fixtureState()).routeRevision)).status,409);
  routeLayers.push(await verifyLayers("parked",[],[origin,b]));
  routeLayers.push(await verifyLayers("planning",[],[origin,b]));
  await until(()=>evaluate("document.querySelector('#reverse-route').disabled"),"reversal locked during planning");
  assert.equal((await reverseApi((await fixtureState()).routeRevision)).status,409);
  routeLayers.push(await verifyLayers("ready",[origin,b],[]));
  await until(()=>evaluate("document.querySelector('#previewinfo').textContent.includes('1.00 公里') && !document.querySelector('#previewinfo').classList.contains('hidden')"),"new preview summary");
  await until(reverseEnabled,"prepared route can be reversed");
  await evaluate("document.querySelector('#reverse-route').click();true");
  await until(reverseUndoVisible,"ready route reversal accepted");
  assert.deepEqual((await fixtureState()).previews,{});
  assert.ok(await evaluate("document.querySelector('#previewinfo').classList.contains('hidden') && document.querySelector('#plan-label').textContent==='規劃路線'"));
  await verifyLayers("ready",[origin,b],[]);
  await evaluate("document.querySelector('#mode-teleport').click();true");
  await until(async()=>JSON.stringify(await coords())===JSON.stringify({road:[],draft:[]}),"other mode clears layers");
  await evaluate("document.querySelector('#mode-route').click();true");
  await until(async()=>JSON.stringify(await coords())===JSON.stringify({road:[origin,b],draft:[]}),"route mode restores B only");
  routeLayers.push(await verifyLayers("stale",[origin,b],[]));
  await until(()=>evaluate("document.querySelector('#previewinfo').textContent.includes('起點已變動') && document.querySelector('#start').disabled"),"stale drawing retained, start disabled");
  routeLayers.push(await verifyLayers("planning",[],[origin,b]));
  await until(()=>evaluate("!document.querySelector('#cancel-plan').classList.contains('hidden')"),"cancel planning visible");
  await evaluate("document.querySelector('#cancel-plan').click();true");
  await until(async()=>!(await fixtureState()).planning,"cancel synthetic plan");
  routeLayers.push(await verifyLayers("failed",[],[origin,b]));
  await until(()=>evaluate("document.querySelector('#routehint').textContent.includes('道路規劃失敗')"),"planning failure visible");
  routeLayers.push(await verifyLayers("parked",[],[origin,b]));
  await until(()=>evaluate("!document.querySelector('#save-route').disabled && !document.querySelector('#routehint').textContent.includes('道路規劃失敗')"),"fresh parked draft and save action");
  await evaluate("(()=>{const loop=document.querySelector('#loop');loop.value='true';loop.dispatchEvent(new Event('change'));return true})()");
  await until(async()=> (await fixtureState()).routeLoop===true,"shared loop option");
  await until(()=>evaluate("!document.querySelector('#save-route').disabled"),"save route after options commit");
  const savedDraft=await fixtureState();
  const savedRoutes=async()=> (await (await fetch(url+'/api/saved')).json()).routes;
  await evaluate("window.prompt=()=> '合成步行路線';document.querySelector('#save-route').click();true");
  await until(async()=> (await savedRoutes()).length===1,"save route from route panel");
  const savedRoute=(await savedRoutes())[0];
  assert.deepEqual(savedRoute.origin,savedDraft.origin);
  assert.deepEqual(savedRoute.stops,savedDraft.routeStops);
  assert.equal(savedRoute.loop,true);
  await evaluate("document.querySelector('#show-saved').click();document.querySelector('#saved-tab-routes').click();true");
  await until(()=>evaluate("document.querySelector('.saved-route-card')?.textContent.includes('合成步行路線')"),"saved route card");
  await evaluate("document.querySelector('#close-saved').click();window.prompt=()=> 'Alpha 合成路線';document.querySelector('#save-route').click();true");
  await until(async()=> (await savedRoutes()).length===2,"save a second route");
  const twoRoutes=await savedRoutes();
  await evaluate("document.querySelector('#show-saved').click();document.querySelector('#saved-tab-routes').click();true");
  const routeNames=()=>evaluate("[...document.querySelectorAll('.saved-route-info strong')].map(n=>n.textContent)");
  await until(async()=> (await routeNames()).length===2,"show both saved routes");
  assert.deepEqual(await routeNames(),["合成步行路線","Alpha 合成路線"]);
  await sortBy("newest");
  assert.deepEqual(await routeNames(),["Alpha 合成路線","合成步行路線"]);
  await sortBy("existing");
  await sortBy("name");
  assert.deepEqual(await routeNames(),["Alpha 合成路線","合成步行路線"]);
  await searchSaved("Alpha");
  assert.deepEqual(await routeNames(),["Alpha 合成路線"]);
  await searchSaved("");
  await sortBy("existing");
  assert.deepEqual(await routeNames(),["合成步行路線","Alpha 合成路線"]);
  assert.deepEqual(await savedRoutes(),twoRoutes);
  await evaluate("const alpha=[...document.querySelectorAll('.saved-route-card')].find(c=>c.innerText.includes('Alpha 合成路線'));alpha.querySelector('summary').click();window.confirm=()=>true;[...alpha.querySelectorAll('button')].find(b=>b.textContent==='刪除').click();true");
  await until(async()=> (await routeNames()).length===1,"remove only the second synthetic route");
  assert.equal(await evaluate("document.querySelector('.saved-route-info small').textContent"),savedDraft.routeStops.length+" 個路點");
  assert.equal(await evaluate("document.querySelector('.saved-route-card details').open"),false);
  await evaluate("document.querySelector('.saved-route-card summary').click();true");
  assert.equal(await evaluate("document.querySelector('.saved-route-card details').open"),true);
  await evaluate("window.prompt=()=> '改名合成路線';[...document.querySelectorAll('.saved-route-card button')].find(b=>b.textContent==='改名').click();true");
  await until(()=>evaluate("document.querySelector('.saved-route-card')?.textContent.includes('改名合成路線')"),"rename route");
  const newStart={lat:25.029,lon:121.562};
  const setNewStart=await fetch(url+"/api/teleport",{
    method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify(newStart)
  });
  assert.ok(setNewStart.ok);
  await evaluate("window.confirm=()=>true;[...document.querySelectorAll('.saved-route-card button')].find(b=>b.textContent==='載入').click();true");
  await until(()=>evaluate("!document.querySelector('#saved-dialog').open"),"load route only as draft");
  const loadedDraft=await fixtureState();
  assert.deepEqual(loadedDraft.origin,newStart);
  assert.deepEqual(loadedDraft.routeStops,[savedDraft.origin,...savedDraft.routeStops]);
  assert.equal(loadedDraft.routeLoop,true);
  assert.deepEqual(loadedDraft.position,newStart);
  await evaluate("document.querySelector('#show-saved').click();document.querySelector('#saved-tab-routes').click();true");
  await until(()=>evaluate("!!document.querySelector('.saved-route-card')"),"reopen route library");
  await evaluate("const menu=document.querySelector('.saved-route-card details');if(!menu.open)menu.querySelector('summary').click();true");
  await evaluate("[...document.querySelectorAll('.saved-route-card button')].find(b=>b.textContent==='選取原起點').click();true");
  assert.deepEqual((await fixtureState()).position,newStart,"selecting the original start does not teleport");
  assert.equal(await evaluate("document.querySelector('#coordinate').value"),savedDraft.origin.lat.toFixed(6)+", "+savedDraft.origin.lon.toFixed(6));
  await evaluate("document.querySelector('#mode-route').click();document.querySelector('#show-saved').click();document.querySelector('#saved-tab-routes').click();true");
  await until(()=>evaluate("!!document.querySelector('.saved-route-card')"),"reopen route library after selecting the start");
  await evaluate("const details=document.querySelector('.saved-route-card details');if(!details.open)details.querySelector('summary').click();true");
  await evaluate("[...document.querySelectorAll('.saved-route-card button')].find(b=>b.textContent==='刪除').click();true");
  await until(async()=> (await savedRoutes()).length===0,"delete route without altering draft");
  assert.deepEqual((await fixtureState()).routeStops,loadedDraft.routeStops);
  await evaluate("document.querySelector('#close-saved').click();true");
  console.log('Route favourites: save, origin/loop/order retention, rename, load-only, delete; planning cancellation, visible failure and stale preview verified.');
  routeLayers.push(await verifyLayers("cleared",[],[]));
  // Right-click map actions use the existing UI and only the loopback fixture.
  const contextVisible=()=>evaluate("!document.querySelector('#map-context-menu').classList.contains('hidden')");
  const rightClick=async (x,y)=>{
    await call("Input.dispatchMouseEvent",{type:"mouseMoved",x,y});
    await call("Input.dispatchMouseEvent",{type:"mousePressed",x,y,button:"right",buttons:2,clickCount:1});
    await call("Input.dispatchMouseEvent",{type:"mouseReleased",x,y,button:"right",buttons:0,clickCount:1});
  };
  const mapPoint=await evaluate("(()=>{const r=window.__qaRouteMap.getCanvas().getBoundingClientRect();return {x:Math.round(r.x+r.width*.38),y:Math.round(r.y+r.height*.40)}})()");
  const rightClickMap=()=>rightClick(mapPoint.x,mapPoint.y);
  await until(()=>evaluate("!document.querySelector('#add').disabled && document.querySelector('#pointcount').textContent.startsWith('0 /')"),"empty editable route");
  const beforePick = await fixtureState();
  await call("Input.dispatchMouseEvent",{type:"mousePressed",...mapPoint,button:"left",buttons:1,clickCount:1});
  await call("Input.dispatchMouseEvent",{type:"mouseReleased",...mapPoint,button:"left",buttons:0,clickCount:1});
  await until(()=>evaluate("document.querySelector('#add-map-selection').getClientRects().length > 0"),"selected map point offers add");
  assert.deepEqual((await fixtureState()).routeStops,beforePick.routeStops);
  await evaluate("document.querySelector('#add-map-selection').click();true");
  await until(async()=> (await fixtureState()).routeStops.length===1,"explicitly add selected map point");
  await until(()=>evaluate("document.querySelector('#add-map-selection').classList.contains('hidden') && !document.querySelector('#undo').disabled"),"shortcut clears after add");
  await evaluate("document.querySelector('#undo').click();true");
  await until(()=>evaluate("!document.querySelector('#add').disabled && document.querySelector('#pointcount').textContent.startsWith('0 /')"),"restore empty route after selection");
  const beforeMenu=await fixtureState();
  const previousCoordinate=await evaluate("document.querySelector('#coordinate').value");
  await rightClickMap();
  await until(contextVisible,"route context menu");
  assert.equal(await evaluate("document.querySelector('#map-context-label').textContent"),"加入路點");
  assert.equal(await evaluate("document.querySelector('#coordinate').value"),previousCoordinate);
  assert.deepEqual((await fixtureState()).routeStops,beforeMenu.routeStops,"opening the menu never edits the draft");
  await evaluate("document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',bubbles:true}));true");
  assert.equal(await contextVisible(),false);
  await evaluate("window.__qaRouteMap.once('contextmenu',e=>{const p=e.lngLat.wrap();window.__contextEventPoint={lat:Number(p.lat.toFixed(6)),lon:Number(p.lng.toFixed(6))}});true");
  await rightClickMap();
  await until(contextVisible,"reopened route context menu");
  const eventPoint=await evaluate("window.__contextEventPoint");
  assert.ok(eventPoint && Number.isFinite(eventPoint.lat) && Number.isFinite(eventPoint.lon));
  const expectedCoordinate=eventPoint.lat.toFixed(6)+", "+eventPoint.lon.toFixed(6);
  assert.equal(await evaluate("document.querySelector('#map-context-coordinate').textContent"),expectedCoordinate);
  await evaluate("Object.defineProperty(navigator,'clipboard',{configurable:true,value:{writeText:async value=>{window.__copiedContextCoordinate=value}}});true");
  await evaluate("document.querySelector('#map-context-copy').click();true");
  await until(()=>evaluate("window.__copiedContextCoordinate"),"copy context coordinate");
  assert.equal(await evaluate("window.__copiedContextCoordinate"),expectedCoordinate);
  assert.deepEqual(await fixtureState(),beforeMenu,"copy never changes route or device state");
  assert.equal(await evaluate("document.querySelector('#coordinate').value"),previousCoordinate);
  await evaluate("delete navigator.clipboard;true");
  await rightClickMap();
  await until(contextVisible,"reopen after copying");
  await evaluate("document.querySelector('#map-context-action').click();true");
  await until(async()=> (await fixtureState()).routeStops.length===1,"one synthetic waypoint added");
  const added=await fixtureState();
  assert.equal(added.routeRevision,beforeMenu.routeRevision+1);
  assert.deepEqual(added.routeStops[0],eventPoint);
  assert.equal(added.phase,beforeMenu.phase,"adding a waypoint never starts a route");
  assert.deepEqual(added.position,beforeMenu.position,"adding a waypoint never changes position");
  assert.equal(await contextVisible(),false);
  // The additional route-menu actions are camera/draft operations only.
  await until(()=>evaluate("!document.querySelector('#set-origin').disabled"),"origin editor ready");
  const contextAt=point=>evaluate("(()=>{const m=window.__qaRouteMap;m.fire('contextmenu',{lngLat:new (m.getCenter().constructor)("+point.lon+","+point.lat+"),originalEvent:new MouseEvent('contextmenu',{button:2,clientX:100,clientY:100,cancelable:true})});return true})()");
  const savedPlaces=async()=> (await (await fetch(url+'/api/saved')).json()).places;
  const placeCount=(await savedPlaces()).length;
  const beforeSaving=await fixtureState();
  const clickedPlace={lat:25.0152,lon:121.5152};
  await contextAt(clickedPlace);
  await until(contextVisible,"route menu with save action");
  assert.equal((await savedPlaces()).length,placeCount,"opening the menu does not save");
  await evaluate("document.querySelector('#map-context-save').click();true");
  await until(async()=> (await savedPlaces()).length===placeCount+1,"right-click place saved");
  assert.deepEqual((await savedPlaces()).at(-1).position,clickedPlace);
  await until(()=>evaluate("!document.querySelector('#saved-add-button').disabled"),"save action ready again");

  const differentInput="25.05, 121.51";
  await evaluate("document.querySelector('#coordinate').value="+JSON.stringify(differentInput)+";document.querySelector('#saved-add-button').click();true");
  await until(async()=> (await savedPlaces()).length===placeCount+2,"current simulated position saved");
  assert.deepEqual((await savedPlaces()).at(-1).position,beforeSaving.position);
  assert.equal(await evaluate("document.querySelector('#coordinate').value"),differentInput);
  assert.deepEqual(await fixtureState(),beforeSaving,"saving does not mutate device or route state");
  assert.equal(await evaluate("document.querySelector('#plan svg')?.getAttribute('aria-hidden')"),"true");
  await evaluate("document.querySelector('#close-saved').click();true");

  const newOrigin={lat:25.015,lon:121.515};
  const beforeOrigin=await fixtureState();
  await contextAt(newOrigin);
  await until(contextVisible,"route menu with origin action");
  assert.equal(await evaluate("document.querySelector('#map-context-origin').classList.contains('hidden')"),false);
  await evaluate("document.querySelector('#map-context-view').click();true");
  assert.deepEqual(await fixtureState(),beforeOrigin,"camera-only action leaves draft and device state unchanged");
  await contextAt(newOrigin);
  await until(contextVisible,"reopen origin menu");
  await evaluate("window.confirm=()=>false;document.querySelector('#map-context-origin').click();true");
  assert.deepEqual(await fixtureState(),beforeOrigin,"cancelled origin action never edits state");
  await contextAt(newOrigin);
  await until(contextVisible,"explicit origin action");
  await evaluate("window.confirm=()=>true;document.querySelector('#map-context-origin').click();true");
  await until(async()=>JSON.stringify((await fixtureState()).origin)===JSON.stringify(newOrigin),"origin updated by exact revision");
  const afterOrigin=await fixtureState();
  assert.equal(afterOrigin.routeRevision,beforeOrigin.routeRevision+1);
  assert.deepEqual(afterOrigin.routeStops,beforeOrigin.routeStops);
  assert.deepEqual(afterOrigin.position,beforeOrigin.position,"new route origin does not move device");
  assert.equal(afterOrigin.phase,beforeOrigin.phase);
  assert.deepEqual(afterOrigin.previews,{});
  await until(()=>evaluate("!document.querySelector('#set-origin').disabled"),"origin edit settled");
  await evaluate("document.querySelector('#mode-teleport').click();true");
  await rightClickMap();
  const contextActionVisible=id=>evaluate("!document.querySelector('#map-context-"+id+"').classList.contains('hidden')");
  assert.equal(await contextVisible(),true,"saving remains available without mock permission");
  assert.equal(await contextActionVisible("action"),false,"permission not granted: no test-position action");
  assert.equal(await contextActionVisible("view"),true,"camera-only inspection does not require position permission");
  const beforeTeleportView=await fixtureState();
  const beforeTeleportInput=await evaluate("document.querySelector('#coordinate').value");
  await evaluate("document.querySelector('#map-context-view').click();true");
  assert.equal(await contextVisible(),false,"camera action closes menu");
  assert.deepEqual(await fixtureState(),beforeTeleportView,"camera action does not change device or route state");
  assert.equal(await evaluate("document.querySelector('#coordinate').value"),beforeTeleportInput,"camera action does not replace coordinate input");
  const permission=await fetch(url+"/api/preview/mock-permission",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({approved:true})});
  assert.ok(permission.ok);
  await until(async()=>{await rightClickMap();return await contextVisible()&&await contextActionVisible("action")},"authorised synthetic test position menu");
  assert.equal(await evaluate("document.querySelector('#map-context-label').textContent"),"瞬移至此");
  const beforeCancel=await fixtureState();
  await evaluate("window.__contextConfirmCount=0;window.confirm=()=>{window.__contextConfirmCount++;return false};document.querySelector('#map-context-action').click();true");
  assert.equal(await evaluate("window.__contextConfirmCount"),1,"original confirmation is mandatory");
  assert.deepEqual((await fixtureState()).position,beforeCancel.position,"cancelled test leaves position unchanged");
  assert.equal(await contextVisible(),false);
  await rightClickMap();
  await until(contextVisible,"reopened test position menu");
  await evaluate("document.querySelector('#mode-route').click();true");
  assert.equal(await contextVisible(),false,"mode change dismisses stale menu");
  // Check viewport clamping using the real map event at the window edge.
  await evaluate("(()=>{const m=window.__qaRouteMap;m.fire('contextmenu',{lngLat:m.getCenter(),originalEvent:new MouseEvent('contextmenu',{button:2,clientX:innerWidth-1,clientY:innerHeight-1,cancelable:true})});return true})()");
  await until(contextVisible,"edge menu");
  assert.ok(await evaluate("(()=>{const r=document.querySelector('#map-context-menu').getBoundingClientRect();return r.left>=0&&r.top>=0&&r.right<=innerWidth&&r.bottom<=innerHeight})()"));
  await evaluate("document.body.dispatchEvent(new PointerEvent('pointerdown',{bubbles:true}));true");
  assert.equal(await contextVisible(),false,"outside interaction dismisses menu");
  await fetch(url+"/api/preview/route-state",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({scenario:"active"})});
  await until(()=>evaluate("document.querySelector('#add').disabled"),"route editing locked while active");
  await rightClickMap();
  assert.equal(await contextVisible(),true);
  assert.equal(await contextActionVisible("save"),true);
  for(const action of ["action","view","origin"])assert.equal(await contextActionVisible(action),false);
  await evaluate("document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',bubbles:true}));true");
  console.log("Map context menu: real right-click, current-mode action, exact synthetic waypoint, cancellation/permission, Escape, outside click, viewport clamp and active-route lock verified.");
  // Completion UI is a server-confirmed, one-time event, not a PARKED guess.
  const arrivalVisible=()=>evaluate("!document.querySelector('#route-arrival-notice').classList.contains('hidden')");
  const scenario=async name=>{
    const r=await fetch(url+"/api/preview/route-state",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({scenario:name})});
    assert.ok(r.ok);
  };
  const followVisible=()=>evaluate("!document.querySelector('#route-follow').classList.contains('hidden')");
  const followEnabled=()=>evaluate("document.querySelector('#route-follow').getAttribute('aria-pressed')==='true'");
  const centredOn=point=>evaluate("(()=>{const c=window.__qaRouteMap.getCenter();return Math.abs(c.lat-"+point.lat+")<0.00001&&Math.abs(c.lng-"+point.lon+")<0.00001})()");
  await until(followVisible,"active route follow control");
  const legPoints = name => evaluate("(async()=>{const source=window.__qaRouteMap?.getSource('"+name+"');if(!source)return null;return (await source.getData()).features[0]?.geometry.coordinates||[]})()");
  await until(async()=>JSON.stringify(await legPoints('bee-active-leg'))===JSON.stringify([origin,a]),"active leg is highlighted");
  assert.equal(await evaluate("window.__qaRouteMap.getPaintProperty('bee-active-leg-line','line-width')"),8);
  assert.equal(await followEnabled(),false,"following is opt-in");
  const beforeFollow=await fixtureState();
  await evaluate("document.querySelector('#route-follow').click();true");
  await until(followEnabled,"follow selected");
  await until(()=>centredOn(beforeFollow.position),"initial follow camera");
  assert.deepEqual((await fixtureState()).position,beforeFollow.position,"camera action does not mutate phone state");
  await scenario("active-next");
  const nextPosition=(await fixtureState()).position;
  await until(()=>centredOn(nextPosition),"camera follows subsequent confirmed position");
  const mid=[121.5654,25.036];
  await until(async()=>JSON.stringify(await legPoints('bee-completed-leg'))===JSON.stringify([origin,mid])&&JSON.stringify(await legPoints('bee-active-leg'))===JSON.stringify([mid,a]),"leg colours change while full road remains unchanged");
  await evaluate("window.__qaRouteMap.fire('dragstart');true");
  assert.equal(await followEnabled(),false,"manual drag releases following");
  await evaluate("document.querySelector('#route-follow').click();true");
  await until(followEnabled,"follow can be re-enabled explicitly");
  assert.equal(await arrivalVisible(),false,"active route does not alert");
  await scenario("parked");
  await until(async()=>!await followVisible(),"route completion/stop removes follow action");
  assert.equal(await followEnabled(),false,"no following of a parked route");
  await until(async()=>JSON.stringify(await legPoints('bee-active-leg'))==='[]'&&JSON.stringify(await legPoints('bee-completed-leg'))==='[]',"parked route clears leg highlights");
  console.log("Route camera follow: opt-in, confirmed position updates, no phone mutation, manual drag release, stop clearing verified.");
  await until(()=>evaluate("!document.querySelector('#add').disabled"),"manual parked snapshot");
  assert.equal(await arrivalVisible(),false,"manual stop does not alert");
  await scenario("arrived");
  await until(arrivalVisible,"confirmed arrival notice");
  assert.ok(await evaluate("document.querySelector('#route-arrival-notice').innerText.includes('路線已完成')"));
  assert.ok(await evaluate("(()=>{const r=document.querySelector('#route-arrival-notice').getBoundingClientRect();return r.left>=0&&r.right<=innerWidth&&r.top>=0&&r.bottom<=innerHeight})()"));
  await evaluate("document.querySelector('#route-arrival-dismiss').click();true");
  assert.equal(await arrivalVisible(),false);
  await delay(2500);
  assert.equal(await arrivalVisible(),false,"polling does not reopen dismissed notice");
  await scenario("active");
  await until(()=>evaluate("document.querySelector('#add').disabled"),"new active route");
  await scenario("arrived");
  await until(arrivalVisible,"second distinct natural arrival");
  await session({offline:true});
  await until(async()=>await connectionText()==="暫時離線","temporary offline status");
  assert.equal(await hasOnlineIndicator(),false);
  assert.ok(await evaluate("document.querySelector('#message').textContent.includes('原分頁繼續')"));
  await until(()=>evaluate("document.querySelector('#route-arrival-detail').textContent.includes('暫時離線')"),"previous confirmed arrival retained offline");
  assert.equal(await arrivalVisible(),true);
  await session({offline:false,seconds:240});
  await until(async()=>await connectionText()==="已連線","same open page reconnects");
  assert.equal(await evaluate("document.querySelector('#message').textContent.includes('原分頁繼續')"),false);
  const renewalVisible=()=>evaluate("!document.querySelector('#renewal-notice').classList.contains('hidden')");
  await until(renewalVisible,"pre-expiry renewal prompt");
  assert.equal((await session({})).renewRequested,false,"prompt never renews automatically");
  await evaluate("document.querySelector('#renewal-decline').click();true");
  assert.equal(await renewalVisible(),false);
  await delay(2500);
  assert.equal(await renewalVisible(),false,"dismissal stays hidden for the same session");
  await evaluate("document.querySelector('#session-renew').click();true");
  await until(async()=> (await session({})).renewRequested,"explicit renewal request");
  assert.equal((await fixtureState()).sessionExpiresInSeconds,240,"no extension before phone approval");
  await session({approve:true});
  await until(async()=> (await fixtureState()).sessionExpiresInSeconds===7200,"phone-approved renewal");
  await until(async()=>!await renewalVisible(),"renewal prompt closes after approval");
  assert.equal(await arrivalVisible(),true,"same-browser renewal retains prior arrival notice without replay");
  console.log('Leg highlight, retained confirmed arrival during network loss, explicit renewal and approval verified.');
  await scenario("parked");
  await until(async()=>!await arrivalVisible(),"superseded arrival notice dismissed");
  console.log("Route completion notice: natural arrivals, manual stop, dismissal across polls, subsequent route and stale clearing verified.");
  const restore=await fetch(url+"/api/control",{
    method:"POST", headers:{"Content-Type":"application/json"},
    body:JSON.stringify({action:"restore-real"})
  });
  assert.ok(restore.ok);
  await evaluate("document.querySelector('#show-saved').click();true");
  await until(()=>evaluate("!document.querySelector('#saved-list').textContent.includes('正在讀取收藏')"),"favourites loaded");
  await evaluate("document.querySelector('#saved-add-button').click();true");
  await until(()=>evaluate("document.querySelector('#saved-enrich-status').textContent.includes('目前沒有模擬位置')"),"missing simulated position feedback");
  assert.equal((await savedPlaces()).length,placeCount+2,"no fallback to draft or real location");
  await evaluate("document.querySelector('#close-saved').click();true");
  await session({seconds:0});
  await until(async()=>await connectionText()==="請重新配對","server-rejected session returns to pairing");
  assert.equal(await hasOnlineIndicator(),false);
  assert.equal(await renewalVisible(),false);
  await session({seconds:7200});
  await pair();
  await until(async()=>await connectionText()==="已連線","new pairing after rejected session");
  await session({seconds:4});
  await until(()=>evaluate("document.querySelector('#session-expiry').textContent.includes('快到期 00:00:0')"),"short authorization deadline received");
  await session({offline:true});
  await until(async()=>await connectionText()==="已到期 · 重新配對","local deadline closes browser session offline");
  assert.equal(await hasOnlineIndicator(),false);
  assert.equal(await evaluate("document.body.classList.contains('remote-active')"),false);
  await session({offline:false,seconds:7200});
  await pair();
  await until(async()=>await connectionText()==="已連線","new pairing before reload");
  await session({requireStateToken:true});
  const pairedDocument = await evaluate("performance.timeOrigin");
  await call("Page.reload");
  await until(async()=>await evaluate("performance.timeOrigin")!==pairedDocument&&
    await connectionText()==="已連線","new document restores the still-authorized tab session");
  assert.equal(await hasOnlineIndicator(),true);
  assert.equal(await evaluate("document.querySelector('#pairbox').style.display"),"none");
  const restoredDocument = await evaluate("performance.timeOrigin");
  await session({seconds:0});
  await call("Page.reload");
  await until(()=>evaluate(`performance.timeOrigin!==${restoredDocument}&&
    ['等待配對','請重新配對'].includes(document.querySelector('#connection')?.textContent)&&
    sessionStorage.getItem('pikminbee-lan-session')===null`),"new document clears the revoked session");
  assert.equal(await hasOnlineIndicator(),false);
  console.log("Connection states, temporary recovery, revocation, offline expiry and reload verified.");
  console.log(JSON.stringify({dark,light,saved,routeLayers,verified:"synthetic browser; no phone or external map tiles"},null,2));
  }
}finally{
  socket?.close();
  browser?.kill();preview?.kill();
  await delay(500);
  await rm(profile,{recursive:true,force:true,maxRetries:2,retryDelay:300}).catch(()=>{});
}
