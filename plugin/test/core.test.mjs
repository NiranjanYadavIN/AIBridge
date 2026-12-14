import test from "node:test";
import assert from "node:assert/strict";
import {authorizePages,registry,exactHttps} from "../src/policy.mjs";
import {reserveReads,quotaStatus,QuotaLedger} from "../src/ledger.mjs";
import {fetchPage,boundedBytes} from "../src/lite.mjs";
import worker from "../src/index.mjs";
import {createServer} from "../src/mcp.mjs";
import {Client} from "@modelcontextprotocol/sdk/client/index.js";
import {InMemoryTransport} from "@modelcontextprotocol/sdk/inMemory.js";
const url="https://docs.owner-domain.com/page";
const source=JSON.stringify([{url,ownerControlled:true,authorization:"test-only owner permission"}]);
const a="a".repeat(64),b="b".repeat(64);
test("exact authorized URLs only; no redirects or arbitrary private targets",()=>{
  const sources=registry(source);assert.deepEqual(authorizePages([url],sources),[url]);
  for(const x of ["http://docs.owner-domain.com/page","https://127.0.0.1/","https://[::1]/","https://169.254.169.254/","https://foo.local/","https://user@docs.owner-domain.com/page","https://docs.owner-domain.com/page?q=x","https://docs.owner-domain.com:443/page","https://docs.owner-domain.com/%2e%2e/page"])assert.throws(()=>exactHttps(x));
  assert.throws(()=>authorizePages(["https://other-domain.com/"],sources));assert.throws(()=>authorizePages([url,url],sources));assert.throws(()=>registry('[{"url":"https://foo.com/"}]'));
});
test("quota boundaries, principal isolation, day rollover and invalid amounts",()=>{
  let s;for(let i=0;i<50;i++)s=reserveReads(s,a,1,"2026-12-14");
  assert.throws(()=>reserveReads(s,a,1,"2026-12-14"),/exhausted/);
  assert.equal(quotaStatus(s,b,"2026-12-14").remainingReads,50);
  for(let u=1;u<=9;u++){const p=u.toString(16).repeat(64);for(let i=0;i<50;i++)s=reserveReads(s,p,1,"2026-12-14");}
  assert.equal(s.total,500);assert.throws(()=>reserveReads(s,b,1,"2026-12-14"));
  assert.equal(reserveReads(s,b,1,"2026-12-15").total,1);
  for(const n of [-1,0,1.2,NaN,4])assert.throws(()=>reserveReads(s,b,n,"2026-12-15"));
});
test("bounded body and blocked redirects do not parse",async()=>{
  assert.deepEqual([...await boundedBytes(new Response("abc").body,3)],[97,98,99]);
  await assert.rejects(boundedBytes(new Response("abcd").body,3),/size limit/);
  let parsed=0;const extract=async()=>{parsed++;return {data:{title:"Owned page"},truncated:false};};
  await assert.rejects(fetchPage(url,["title"],{fetcher:async()=>new Response(null,{status:302,headers:{location:"https://other-domain.com/"}}),extract}),/Redirects/);
  assert.equal(parsed,0);
  const result=await fetchPage(url,["title"],{fetcher:async(u,o)=>{assert.equal(u,url);assert.equal(o.redirect,"manual");return new Response("<title>Owned page</title>",{headers:{"content-type":"text/html"}});},extract});
  assert.equal(result.usage.browserMs,0);assert.equal(parsed,1);
});
test("unconfigured worker cannot run MCP and no browser or anonymous bypass",async()=>{
  const r=await worker.fetch(new Request("https://worker-domain.com/mcp",{method:"POST"}),{});
  assert.equal(r.status,503);
  const h=await worker.fetch(new Request("https://worker-domain.com/health"),{});
  assert.equal((await h.json()).browserEnabled,false);
});
test("SDK client lists tools and calls real handlers with injected origin and quota test doubles",async()=>{
  let reservations=0,reads=0;
  const server=createServer({EXECUTION_ENABLED:"true",APPROVED_SOURCES_JSON:source},a,{meter:async(_e,op,_p,count)=>{if(op==="reserve")reservations+=count;return {ok:true,remainingReads:49};},read:async u=>{reads++;return {status:"SUCCEEDED",sourceUrl:u,data:{title:"test double"}};}});
  const client=new Client({name:"test",version:"1"});const [ct,st]=InMemoryTransport.createLinkedPair();await server.connect(st);await client.connect(ct);
  try{
    const tools=await client.listTools();assert.deepEqual(tools.tools.map(t=>t.name).sort(),["extract_records","fetch_page","read_pages","usage_status"]);
    const denied=await client.callTool({name:"fetch_page",arguments:{url:"https://other-domain.com/",fields:["title"]}});assert.equal(denied.isError,true);assert.equal(reads,0);assert.equal(reservations,0);
    const ok=await client.callTool({name:"fetch_page",arguments:{url,fields:["title"]}});assert.equal(ok.isError,false);assert.equal(reads,1);assert.equal(reservations,1);
  }finally{await client.close();await server.close();}
});
