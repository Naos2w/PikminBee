// Local, isolated Chromium CSS layout regression. No real phone or API calls.
// Inline the packaged controller stylesheet and omit the runtime script and map stylesheet.
// Only reproduce responsive DOM states; do not execute app commands.
import assert from "node:assert/strict";
import {spawn} from "node:child_process";
import {mkdtemp,readFile,rm} from "node:fs/promises";
import {tmpdir} from "node:os";
import {join} from "node:path";
const chrome=process.env.PIKMINBEE_CHROME || "C:/Program Files/Google/Chrome/Application/chrome.exe";
const delay=ms=>new Promise(r=>setTimeout(r,ms));
let browser,profile,socket;

async function stopBrowser() {
  if(browser?.pid && browser.exitCode===null && browser.signalCode===null){
    browser.kill();
    const deadline=performance.now()+2000;
    while(browser.exitCode===null && browser.signalCode===null && performance.now()<deadline)await delay(50);
    assert.ok(browser.exitCode!==null || browser.signalCode!==null,`Chromium PID ${browser.pid} did not exit`);
  }
  if(profile)await rm(profile,{recursive:true,force:true,maxRetries:5,retryDelay:200});
  browser=undefined;
  profile=undefined;
}

async function startLayoutBrowser() {
  const attempts=process.env.GITHUB_ACTIONS==="true"?3:1;
  const errors=[];
  for(let attempt=0;attempt<attempts;attempt++){
    profile=await mkdtemp(join(tmpdir(),"pikminbee-help-layout-"));
    const flags=["--headless=new","--no-first-run","--no-default-browser-check","--disable-extensions",
      "--remote-debugging-address=127.0.0.1","--remote-debugging-port=0","--user-data-dir="+profile];
    if(process.platform==="linux")flags.push("--disable-dev-shm-usage");
    browser=spawn(chrome,[...flags,"about:blank"],{stdio:["ignore","ignore","pipe"]});
    let diagnostic="",spawnError;
    browser.stderr?.on("data",data=>{diagnostic=(diagnostic+data.toString("utf8")).slice(-4096)});
    browser.once("error",error=>{spawnError=error});
    const deadline=performance.now()+25000;
    while(performance.now()<deadline && !spawnError && browser.exitCode===null && browser.signalCode===null){
      try{
        const port=(await readFile(join(profile,"DevToolsActivePort"),"utf8")).split(/\r?\n/)[0];
        if(/^\d+$/.test(port)){
          const response=await fetch("http://127.0.0.1:"+port+"/json/list",{signal:AbortSignal.timeout(1200)});
          if(response.ok){
            const page=(await response.json()).find(tab=>tab.type==="page");
            if(page?.webSocketDebuggerUrl)return page.webSocketDebuggerUrl;
          }
        }
      }catch{}
      await delay(125);
    }
    errors.push(`attempt ${attempt+1}, exit ${browser.exitCode??browser.signalCode??"timeout"}: ${spawnError?.message??diagnostic.trim()}`);
    await stopBrowser();
  }
  throw Error("Could not start the offline layout Chromium:\n"+errors.join("\n"));
}

try{
  const source=await readFile("app/src/main/assets/lan/index.html","utf8");
  const controllerCss=await readFile("app/src/main/assets/lan/controller.css","utf8");
  const controllerLink='<link rel="stylesheet" href="/controller.css">';
  assert.ok(source.includes(controllerLink),"packaged controller stylesheet link");
  const html=source.replace(/<script\b[^>]*>[\s\S]*?<\/script>/gi,"")
    .replace(controllerLink,()=>"<style>"+controllerCss+"</style>")
    .replace(/<link\b[^>]*rel="stylesheet"[^>]*>/gi,"")
    .replace(/<head>/i,'<head><meta http-equiv="Content-Security-Policy" content="default-src \'none\'; style-src \'unsafe-inline\'; img-src data:; script-src \'none\'">');
  socket=new WebSocket(await startLayoutBrowser());
  await new Promise((resolve,reject)=>{socket.addEventListener("open",resolve,{once:true});socket.addEventListener("error",reject,{once:true})});
  let seq=0;const pending=new Map();
  socket.addEventListener("message",e=>{const msg=JSON.parse(e.data),p=pending.get(msg.id);if(p){pending.delete(msg.id);msg.error?p.reject(Error(msg.error.message)):p.resolve(msg.result)}});
  const call=(method,params={})=>new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});socket.send(JSON.stringify({id,method,params}))});
  const evaluate=async expression=>{const result=await call("Runtime.evaluate",{expression,returnByValue:true,awaitPromise:true});if(result.exceptionDetails)throw Error(result.exceptionDetails.text);return result.result.value};
  await call("Page.enable"); await call("Runtime.enable");
  const frameId=(await call("Page.getFrameTree")).frameTree.frame.id;
  await call("Page.setDocumentContent",{frameId,html});
  const cases=[
    [2560,1440,"desktop"],[1920,1080,"desktop"],[1366,768,"desktop"],
    [1440,540,"desktop"],[1024,768,"tablet"],[800,480,"tablet"],
    [690,920,"tablet"],[760,390,"tablet"],[1280,720,"desktop"],[419,800,"mobile"],[390,844,"mobile"],[320,720,"mobile"]
  ];
  const states=[];
  const inspect=()=>evaluate(`(()=>{
    const panel=document.querySelector("#control-panel"), title=panel.querySelector(".control-title");
    const capture=id=>{
      const el=document.getElementById(id),r=el.getBoundingClientRect(),visible=r.width>0&&r.height>0&&getComputedStyle(el).visibility!=="hidden";
      return {visible,width:r.width,height:r.height,left:r.left,right:r.right,top:r.top,bottom:r.bottom,
        hit:visible&&el.contains(document.elementFromPoint(r.left+r.width/2,r.top+r.height/2))};
    };
    const pr=panel.getBoundingClientRect(), mr=document.querySelector("#map").getBoundingClientRect();
    return {panel:{left:pr.left,right:pr.right,top:pr.top,bottom:pr.bottom,width:pr.width},title:capture("mode-panel-title"),
      help:capture("mode-help"),toggle:capture("panel-toggle"),sheet:capture("sheet-handle"),map:[mr.x,mr.y,mr.width,mr.height],
      horizontalOverflow:panel.scrollWidth>panel.clientWidth+1};
  })()`);
  const inside=(a,b)=>a.left>=b.left-1&&a.right<=b.right+1&&a.top>=b.top-1&&a.bottom<=b.bottom+1;
  for(const [width,height,kind] of cases){
    await call("Emulation.setDeviceMetricsOverride",{width,height,deviceScaleFactor:1,mobile:kind==="mobile"});
    await evaluate(`(()=>{
      document.body.classList.add("remote-active");
      document.body.dataset.device=${JSON.stringify(kind)};
      document.body.dataset.mode="route";
      document.querySelector("#pairbox").classList.add("hidden");
      document.querySelector("#controls").classList.add("is-visible");
      const p=document.querySelector("#control-panel");p.dataset.panel="closed";p.dataset.sheet="collapsed";
      return true
    })()`);
    const label=width+"x"+height+" "+kind;
    const closed=await inspect();
    assert.equal(closed.help.visible,false,label+": help must be hidden while collapsed");
    if(kind==="mobile"){
      assert.equal(closed.toggle.visible,false,label+": desktop toggle hidden on mobile");
      assert.ok(closed.sheet.hit,label+": sheet handle reachable");
    }else{
      assert.ok(closed.toggle.visible&&closed.toggle.hit&&inside(closed.toggle,closed.panel),label+": expand button remains inside and clickable");
      assert.equal(closed.horizontalOverflow,false,label+": collapsed panel has no horizontal overflow");
    }
    await evaluate(`(()=>{const p=document.querySelector("#control-panel");p.dataset.panel="open";p.dataset.sheet="expanded";return true})()`);
    const open=await inspect();
    assert.ok(open.help.visible&&open.help.hit&&inside(open.help,open.panel),label+": expanded help is visible and reachable");
    assert.ok(open.help.width>=44&&open.help.height>=44,label+": help target at least 44px");
    if(kind!=="mobile"){
      assert.ok(open.toggle.visible&&open.toggle.hit&&inside(open.toggle,open.panel),label+": collapse button remains clickable");
      assert.ok(open.help.right<=open.toggle.left-2,label+": distinct help and collapse targets");
      const planReachable=await evaluate(`(()=>{
        const route=document.getElementById("route-panel");
        route.classList.remove("hidden");
        const panel=document.getElementById("control-panel");
        panel.scrollTop=0;
        const plan=document.getElementById("plan"), r=plan.getBoundingClientRect();
        return plan.contains(document.elementFromPoint(r.left+r.width/2,r.top+r.height/2)) &&
          r.top>=panel.querySelector(".control-title").getBoundingClientRect().bottom;
      })()`);
      assert.ok(planReachable,label+": route planning reachable before scrolling");
      assert.ok(open.title.right<=open.help.left+1,label+": title does not overlap help");
    }
    assert.equal(open.horizontalOverflow,false,label+": expanded panel has no horizontal overflow");
    assert.deepEqual(open.map,closed.map,label+": map canvas unchanged");
    // Synthetic GPS details + route status. No device or real location.
    for (const theme of ["light","dark"]) {
      for (const expanded of [false,true]) {
        const geometry=await evaluate(`(()=>{
          document.documentElement.dataset.webTheme=${JSON.stringify(theme)};
          const p=document.querySelector("#control-panel");
          p.dataset.panel=${JSON.stringify(expanded?"open":"closed")};
          p.dataset.sheet=${JSON.stringify(expanded?"expanded":"collapsed")};
          const location=document.getElementById("map-locations");
          location.open=true;
          const walk=document.getElementById("compact-walk-controls");
          walk.classList.remove("hidden");
          document.body.classList.add("has-compact-walk");
          document.getElementById("virtual-location-status").textContent="Synthetic status ".repeat(8);
          document.getElementById("real-location-status").textContent="Synthetic details ".repeat(8);
          const box=id=>{
            const e=document.querySelector(id),r=e.getBoundingClientRect();
            return {left:r.left,right:r.right,top:r.top,bottom:r.bottom,width:r.width,height:r.height,
              hit:e.contains(document.elementFromPoint(r.left+r.width/2,r.top+r.height/2))};
          };
          return {gps:box(".location-details"),summary:box("#map-locations summary"),walk:box("#compact-walk-controls"),
            panel:box("#control-panel"),tools:box(".map-quick-tools"),stop:box("#compact-stop")};
        })()`);
        const overlaps=(a,b)=>Math.min(a.right,b.right)-Math.max(a.left,b.left)>1 &&
          Math.min(a.bottom,b.bottom)-Math.max(a.top,b.top)>1;
        const context=label+" "+theme+" "+(expanded?"expanded":"collapsed");
        assert.ok(!overlaps(geometry.gps,geometry.walk),context+": GPS details must not cover route status");
        assert.ok(!overlaps(geometry.summary,geometry.walk),context+": summary must not cover route status");
        assert.ok(!overlaps(geometry.walk,geometry.panel),context+": route status must not cover drawer/panel");
        assert.ok(!overlaps(geometry.walk,geometry.tools),context+": route status must not cover map tools");
        assert.ok(geometry.stop.hit,context+": stop control must be reachable");
        if(kind!=="mobile") assert.ok(Math.abs(geometry.summary.left-geometry.walk.left)<2,context+": route status in left column");
      }
    }
    // A completed route no longer needs the active controls. The existing
    // notice must remain visible, dismissible and not cover the other panels.
    for (const detailsOpen of [false,true]) {
      const complete=await evaluate(`(()=>{
        const gps=document.getElementById("map-locations");
        gps.open=${JSON.stringify(detailsOpen)};
        document.getElementById("compact-walk-controls").classList.add("hidden");
        document.body.classList.remove("has-compact-walk");
        const notice=document.getElementById("route-arrival-notice");
        notice.classList.remove("hidden");
        const rect=e=>{const r=e.getBoundingClientRect();return {left:r.left,right:r.right,top:r.top,bottom:r.bottom}};
        const dismiss=document.getElementById("route-arrival-dismiss"),r=dismiss.getBoundingClientRect();
        return {notice:rect(notice),gps:rect(gps),panel:rect(document.getElementById("control-panel")),
          hit:dismiss.contains(document.elementFromPoint(r.left+r.width/2,r.top+r.height/2))};
      })()`);
      const overlap=(a,b)=>Math.min(a.right,b.right)-Math.max(a.left,b.left)>1 &&
        Math.min(a.bottom,b.bottom)-Math.max(a.top,b.top)>1;
      assert.ok(complete.hit,label+": arrival dismiss reachable");
      assert.ok(!overlap(complete.notice,complete.gps),label+": arrival does not cover GPS");
      assert.ok(!overlap(complete.notice,complete.panel),label+": arrival does not cover panel");
    }
    await evaluate(`document.getElementById("route-arrival-notice").classList.add("hidden")`);
    await evaluate(`(()=>{document.getElementById("map-locations").open=false;
      document.getElementById("compact-walk-controls").classList.add("hidden");
      document.body.classList.remove("has-compact-walk");return true})()`);
    states.push({viewport:label,collapsed:"pass",expanded:"pass",map:"unchanged",routeLayout:"pass"});
  }
  console.log(JSON.stringify(states,null,2));
  console.log("PASS: "+states.length+" viewport cases, collapsed/expanded layout and pointer hit targets.");
}finally{
  try{socket?.close()}catch{}
  await stopBrowser();
}
