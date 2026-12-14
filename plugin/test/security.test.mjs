import test from "node:test";
import assert from "node:assert/strict";
import {admitRequest} from "../src/rate.mjs";
import {authConfig} from "../src/auth.mjs";
import worker from "../src/index.mjs";
import {siteResponse} from "../src/site.mjs";
import {fetchPage} from "../src/lite.mjs";
const a="a".repeat(64),b="b".repeat(64),now=120000;
test("authenticated request rate budget is separate from read quotas",()=>{
 let s;for(let i=0;i<30;i++)s=admitRequest(s,a,now);
 assert.throws(()=>admitRequest(s,a,now),/Request limit/);
 for(const p of [b,"c".repeat(64),"d".repeat(64)])for(let i=0;i<30;i++)s=admitRequest(s,p,now);
 assert.equal(s.total,120);assert.throws(()=>admitRequest(s,"e".repeat(64),now),/Request limit/);
 assert.equal(admitRequest(s,a,now+60000).total,1);
 assert.throws(()=>admitRequest(undefined,"unknown",now));
});
test("resource configuration exact path, unique invites and issuer-bound JWKS",()=>{
 const env={ISSUER:"https://id.owner-domain.com",JWKS_URL:"https://id.owner-domain.com/jwks",AUDIENCE:"https://bridge.owner-domain.com/mcp",RESOURCE_URL:"https://bridge.owner-domain.com/mcp",REQUIRED_SCOPE:"aibridge:read",INVITED_SUBJECTS_JSON:'["a","b"]'};
 assert.equal(authConfig(env).invites.length,2);
 assert.throws(()=>authConfig({...env,JWKS_URL:"https://foreign-domain.com/jwks"}));
 assert.throws(()=>authConfig({...env,INVITED_SUBJECTS_JSON:'["a","a"]'}));
 assert.throws(()=>authConfig({...env,RESOURCE_URL:"https://bridge.owner-domain.com/other",AUDIENCE:"https://bridge.owner-domain.com/other"}));
});
test("public routes cannot resolve inherited object properties; configured origin enforced",async()=>{
 for(const path of ["constructor","toString","__proto__","/constructor","/unknown"])assert.equal(siteResponse(path),null);
 const r=await worker.fetch(new Request("https://foreign-domain.com/health"),{RESOURCE_URL:"https://bridge.owner-domain.com/mcp"});
 assert.equal(r.status,403);assert.equal(r.headers.get("cache-control"),"no-store");
});
test("unexpected final URL or followed redirect denied before parser",async()=>{
 const url="https://owner-domain.com/page";let parsed=0;
 const response=new Response("fixture",{headers:{"content-type":"text/html"}});
 Object.defineProperty(response,"url",{value:"https://other-domain.com/page"});
 await assert.rejects(fetchPage(url,["title"],{fetcher:async()=>response,extract:async()=>{parsed++;}}),/does not match/);
 assert.equal(parsed,0);
});
