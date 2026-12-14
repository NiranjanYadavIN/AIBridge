import test from "node:test";
import assert from "node:assert/strict";
import {reserveBrowser,attachSession,finishBrowser,browserStatus} from "../src/browser-meter.mjs";
import {defaults,readSettings} from "../src/settings.mjs";
import {renderPage} from "../src/render.mjs";
const p="a".repeat(64),q="b".repeat(64),id="11111111-1111-4111-8111-111111111111",next="22222222-2222-4222-8222-222222222222",t=Date.parse("2026-12-14T12:00:00Z"),day=86400000;
const c=defaults();c.beta.browserEnabled=true;
test("browser reserve before launch, global lock, 30s user cap, grant expiry and day rollover",()=>{
 let s=reserveBrowser(undefined,p,id,t,c.beta,c.launchDraft);assert.equal(s.active.reservedMs,30000);assert.equal(s.grants[p].usedMs,30000);
 assert.throws(()=>reserveBrowser(s,q,next,t,c.beta,c.launchDraft),/unresolved/);
 s=attachSession(s,p,id,"provider-session");assert.throws(()=>attachSession(s,q,id,"other"));
 s=finishBrowser(s,p,id,{closed:true,elapsedMs:9000},t+9000);assert.equal(s.active,null);assert.equal(s.grants[p].usedMs,30000);
 assert.throws(()=>reserveBrowser(s,p,next,t+10000,c.beta,c.launchDraft),/Daily/);
 for(let i=1;i<=3;i++){s=reserveBrowser(s,p,next,t+i*day,c.beta,c.launchDraft);s=finishBrowser(s,p,next,{closed:true,elapsedMs:1000},t+i*day+1000);}
 assert.throws(()=>reserveBrowser(s,p,id,t+4*day,c.beta,c.launchDraft),/allowance/);
});
test("uncertain closure retains lock across UTC reset; overrun halts even if closed",()=>{
 let s=reserveBrowser(undefined,p,id,t,c.beta,c.launchDraft);
 s=finishBrowser(s,p,id,{closed:false,elapsedMs:20000},t+20000);assert.equal(s.halted,true);assert.ok(s.active);
 assert.throws(()=>reserveBrowser(s,q,next,t+day,c.beta,c.launchDraft),/reconciliation/);
 let x=reserveBrowser(undefined,p,id,t,c.beta,c.launchDraft);x=finishBrowser(x,p,id,{closed:true,elapsedMs:30001},t+30001);assert.equal(x.halted,true);
 assert.throws(()=>reserveBrowser(undefined,p,id,Date.parse("2026-12-14T23:59:45Z"),c.beta,c.launchDraft),/UTC/);
});
test("legacy configuration migrates with browser disabled; real provider inaccessible by default",async()=>{
 const s=defaults();delete s.beta.browserEnabled;delete s.beta.browserGlobalMs;delete s.beta.browserUserMs;
 assert.equal(readSettings({version:1,updatedAt:"test",settings:s}).settings.beta.browserEnabled,false);
 await assert.rejects(renderPage({},p,"https://owner-domain.com/",["title"]),/not verified/);
});
test("provider acquire failure reserves then halts, never claims a successful render",async()=>{
 const calls=[];const url="https://owner-domain.com/";
 const env={EXECUTION_ENABLED:"true",BROWSER_VERIFIED:"true",APPROVED_SOURCES_JSON:JSON.stringify([{url,ownerControlled:true,authorization:"test fixture"}]),BROWSER:{acquire:async opts=>{assert.deepEqual(opts.guardrails.allowedDomains,["owner-domain.com"]);throw Error("provider unavailable");}}};
 await assert.rejects(renderPage(env,p,url,["title"],{meter:async(_e,op,_p,_n,extra)=>{calls.push({op,extra});}}),/uncertain/);
 assert.deepEqual(calls.map(x=>x.op),["browser_reserve","browser_finish"]);assert.equal(calls[1].extra.closed,false);
});
