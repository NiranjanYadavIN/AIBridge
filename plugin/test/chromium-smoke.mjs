import {inspectFixture,publicSnapshot,executeFixtureSteps,closeSnapshot} from "../src/interaction.mjs";
// Real local Chrome + CDP; Cloudflare session management is an explicit test adapter.
// No public navigation, external traffic, provider account or cloud charge.
import assert from "node:assert/strict";
import {spawn} from "node:child_process";
import {once} from "node:events";
import {mkdtemp,readFile,rm} from "node:fs/promises";
import {tmpdir} from "node:os";
import {join} from "node:path";
import {renderPage,cdp} from "../src/render.mjs";
const executable=process.env.AIBRIDGE_CHROME;
assert.ok(executable,"Set AIBRIDGE_CHROME to a locally installed Chromium or Chrome");
const profile=await mkdtemp(join(tmpdir(),"aibridge-browser-"));
// Use canonical owner fixture host and intercept ALL browser requests before network.
const url="https://aibridge-fixture.com/catalog";
const interactionMode=process.argv.includes("--interaction");
const html="<html data-aibridge-fixture='interaction-v1' data-submits='0'><head><title>Fixture before JS</title></head><body><h1>Starting</h1><p>Static</p><script>document.title='Fixture rendered';document.querySelector('h1').textContent='JS ready';document.querySelector('p').textContent='Inventory: 42';</script><a href='/catalog'>Catalog</a><form id='fixture-form'><label>Query <input id='fixture-query' type='text'></label><label>Region <select id='fixture-region'><option value='north'>North</option><option value='south'>South</option></select></label><label>Details <input id='fixture-details' type='checkbox'></label><button id='fixture-preview' type='button'>Preview</button><button type='submit' id='fixture-submit'>Submit</button></form><output id='fixture-result'></output><script>document.getElementById('fixture-form').addEventListener('submit',e=>{e.preventDefault();document.documentElement.setAttribute('data-submits','1')});document.getElementById('fixture-preview').addEventListener('click',()=>{document.getElementById('fixture-result').textContent=[document.getElementById('fixture-query').value,document.getElementById('fixture-region').value,document.getElementById('fixture-details').checked?'details':'basic'].join('|')});</script></body></html>";
const principal="a".repeat(64),calls=[];
let chrome,ws,exitPromise,closed=false,fulfilled=0,denied=0,chromeStderr="";
async function closeChrome(){
 try{ws?.close();}catch{}
 if(chrome&&chrome.exitCode===null&&chrome.signalCode===null){
  chrome.kill("SIGTERM");
  let timer;
  try{await Promise.race([exitPromise,new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error("Chrome shutdown timed out")),3000);})]);}
  catch{chrome.kill("SIGKILL");await exitPromise;}finally{clearTimeout(timer);}
 }
 closed=true;
}
try{
 chrome=spawn(executable,["--headless=new","--no-sandbox","--disable-dev-shm-usage","--disable-background-networking","--disable-component-update","--disable-sync","--no-first-run","--no-default-browser-check","--host-resolver-rules=MAP * ~NOTFOUND","--remote-debugging-address=127.0.0.1","--remote-debugging-port=0","--user-data-dir="+profile,"about:blank"],{stdio:["ignore","ignore","pipe"]});
 chrome.stderr.on("data",chunk=>{chromeStderr=(chromeStderr+String(chunk)).slice(-12000);});
 exitPromise=once(chrome,"exit");
 let port;
 for(let i=0;i<200;i++){
  if(chrome.exitCode!==null||chrome.signalCode!==null)break;
  try{port=Number((await readFile(join(profile,"DevToolsActivePort"),"utf8")).split("\n")[0]);if(port)break;}catch{}
  await new Promise(r=>setTimeout(r,100));
 }
 assert.ok(port,"Chrome DevTools port unavailable. Exit="+chrome.exitCode+" signal="+chrome.signalCode+" stderr="+chromeStderr);
 const targets=await (await fetch("http://127.0.0.1:"+port+"/json/list")).json();
 const target=targets.find(t=>t.type==="page");assert.ok(target);
 ws=new WebSocket(target.webSocketDebuggerUrl);
 await once(ws,"open");
 const control=cdp(ws);
 let interceptError=null;
 ws.addEventListener("message",event=>{
  let msg;try{msg=JSON.parse(String(event.data));}catch{return;}
  if(msg.method!=="Fetch.requestPaused")return;
  const request=msg.params;
  if(request.request.url===url&&request.request.method==="GET"){
   fulfilled++;
   void control("Fetch.fulfillRequest",{requestId:request.requestId,responseCode:200,responseHeaders:[{name:"Content-Type",value:"text/html; charset=utf-8"}],body:Buffer.from(html).toString("base64")}).catch(e=>{interceptError=e;});
  }else{denied++;void control("Fetch.failRequest",{requestId:request.requestId,errorReason:"BlockedByClient"}).catch(e=>{interceptError=e;});}
 });
 await control("Fetch.enable",{patterns:[{urlPattern:"*"}]});
 const browser={acquire:async opts=>{assert.deepEqual(opts.guardrails.allowedDomains,["aibridge-fixture.com"]);return {sessionId:"local-chrome-test",targets:[{targetId:target.id,type:"page",url:"about:blank"}]};},
 connectSession:async()=>({webSocket:{fetch:async()=>({webSocket:{accept(){},send:v=>ws.send(v),addEventListener:(...a)=>ws.addEventListener(...a),removeEventListener:(...a)=>ws.removeEventListener(...a),close:()=>ws.close()}})}}),
 closeSession:async()=>{await closeChrome();return {status:"closed"};}};
 const env={EXECUTION_ENABLED:"true",BROWSER_VERIFIED:"true",BROWSER:browser,APPROVED_SOURCES_JSON:JSON.stringify([{url,ownerControlled:true,authorization:"local test fixture only"}])};
 const afterReady=interactionMode?async(call,{deadlineAt})=>{
  const snapshot=await inspectFixture(call);const view=publicSnapshot(snapshot);
  const h=k=>view.elements.find(e=>e.key===k).handle;
  try{
   await assert.rejects(executeFixtureSteps(call,snapshot,{generation:view.generation,steps:[{action:"submit",handle:h("preview")}]}),/typed fixture/);
   await assert.rejects(executeFixtureSteps(call,snapshot,{generation:view.generation,steps:[{action:"click",handle:h("query")}]}),/Handle/);
   await assert.rejects(executeFixtureSteps(call,snapshot,{generation:"11111111-1111-4111-8111-111111111111",steps:[{action:"click",handle:h("preview")}]}),/Snapshot/);
   const result=await executeFixtureSteps(call,snapshot,{generation:view.generation,steps:[{action:"fill",handle:h("query"),value:"Widget 42"},{action:"select",handle:h("region"),value:"south"},{action:"check",handle:h("includeDetails"),value:true},{action:"click",handle:h("preview")}]},{deadlineAt});
   assert.equal(result.preview,"Widget 42|south|details");
   assert.equal(result.externalSubmission,false);
   assert.equal(result.completed.length,4);
   await assert.rejects(executeFixtureSteps(call,snapshot,{generation:view.generation,steps:[{action:"click",handle:h("preview")}]}),/Snapshot/);
   return result;
  }finally{await closeSnapshot(call,snapshot);}
 }:undefined;
 const result=await renderPage(env,principal,url,["title","headings","text","links"],{afterReady,meter:async(_env,op,_p,_n,extra)=>{calls.push({op,extra});}});
 if(interactionMode){assert.equal(result.interaction.preview,"Widget 42|south|details");console.log("PASS: real Chromium typed form fill, select, checkbox, preview click, stale/invalid handle rejection, no submission");}
 assert.equal(result.status,"SUCCEEDED");assert.equal(result.data.title,"Fixture rendered");assert.equal(result.data.headings[0].text,"JS ready");assert.match(result.data.text,/Inventory: 42/);assert.deepEqual(result.data.links,[url]);assert.ok(fulfilled>=1);assert.equal(interceptError,null);assert.equal(closed,true);
 assert.deepEqual(calls.map(c=>c.op),["browser_reserve","browser_attach","browser_finish"]);assert.equal(calls[2].extra.closed,true);assert.equal(result.usage.providerBilledMs,null);
 console.log("PASS: real local Chrome JavaScript rendering, CDP result, cleanup and reserve/attach/finish sequencing; provider management is a test adapter.");
}finally{await closeChrome();await rm(profile,{recursive:true,force:true});}
