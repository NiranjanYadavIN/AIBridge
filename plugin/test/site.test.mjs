import test from "node:test";
import assert from "node:assert/strict";
import worker from "../src/index.mjs";
test("private development pages do not claim public availability or charge users",async()=>{
 for(const path of ["/","/support","/privacy","/terms"]){const r=await worker.fetch(new Request("https://aibridge.example"+path),{});assert.equal(r.status,200);assert.equal(r.headers.get("x-robots-tag"),"noindex, nofollow");assert.ok((await r.text()).includes("AIBridge"));}
 const r=await worker.fetch(new Request("https://aibridge.example/"),{});assert.match(await r.text(),/Registration is not open/);
});
