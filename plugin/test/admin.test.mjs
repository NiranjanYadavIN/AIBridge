import test from "node:test";
import assert from "node:assert/strict";
import {defaults,readSettings,updateSettings} from "../src/settings.mjs";
import {reserveReads,quotaStatus} from "../src/ledger.mjs";
import {handleAdmin} from "../src/admin.mjs";
const p="a".repeat(64),day="2026-12-14";
test("strict live caps and versioned commercial draft",()=>{
  const s=defaults();s.launchDraft.freeDailyReads=25;s.launchDraft.welcomeBrowserSeconds=300;
  const next=updateSettings(undefined,0,s);assert.equal(next.version,1);assert.equal(readSettings(next).settings.launchDraft.welcomeBrowserSeconds,300);
  assert.throws(()=>updateSettings(next,0,s),/Reload/);
  for(const bad of [51,-1,1.5]){const x=defaults();x.beta.userReads=bad;assert.throws(()=>updateSettings(undefined,0,x));}
  const x=defaults();x.extra=true;assert.throws(()=>updateSettings(undefined,0,x));
  assert.throws(()=>readSettings(null));
});
test("lowering limits does not erase usage; raising allows remaining only; disabled rejects",()=>{
  const s=reserveReads(undefined,p,3,day);const beta={readsEnabled:true,userReads:2,globalReads:500};
  assert.equal(quotaStatus(s,p,day,beta).remainingReads,0);assert.throws(()=>reserveReads(s,p,1,day,beta));
  beta.userReads=5;assert.equal(reserveReads(s,p,1,day,beta).users[p],4);
  beta.readsEnabled=false;assert.throws(()=>reserveReads(s,p,1,day,beta),/disabled/);
});
test("admin defaults closed; no valid token or cross-origin requests rejected",async()=>{
  const url="https://admin.owner-domain.com/admin/api/settings",env={ADMIN_ENABLED:"true",ADMIN_TOKEN:"x".repeat(48)};
  assert.equal((await handleAdmin(new Request(url),{})).status,404);
  assert.equal((await handleAdmin(new Request(url),env)).status,401);
  assert.equal((await handleAdmin(new Request(url,{headers:{origin:"https://other-domain.com",authorization:"Bearer "+env.ADMIN_TOKEN}}),env)).status,403);
});
