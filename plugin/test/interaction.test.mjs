import test from "node:test";
import assert from "node:assert/strict";
import {executeFixtureSteps,publicSnapshot} from "../src/interaction.mjs";
const generation="11111111-1111-4111-8111-111111111111",handle="22222222-2222-4222-8222-222222222222";
const snapshot=()=>({generation,used:false,items:new Map([[handle,{name:"query",spec:{kind:"fill"},objectId:"internal-id"}]])});
test("typed plan validation rejects arbitrary actions, scripts, unknown handles, stale snapshots before any CDP call",async()=>{
 let calls=0;const call=async()=>{calls++;throw Error("unexpected");};
 const s=snapshot();
 for(const steps of [[{action:"submit",handle}],[{action:"fill",handle,value:"ok",selector:"body"}],[{action:"click",handle}],[{action:"fill",handle:generation,value:"ok"}],Array.from({length:9},()=>({action:"fill",handle,value:"ok"}))])await assert.rejects(executeFixtureSteps(call,s,{generation,steps}));
 await assert.rejects(executeFixtureSteps(call,s,{generation:handle,steps:[{action:"fill",handle,value:"ok"}]}),/Snapshot/);
 assert.equal(calls,0);assert.equal(s.used,false);
 assert.equal(publicSnapshot(s).elements[0].objectId,undefined);
});
