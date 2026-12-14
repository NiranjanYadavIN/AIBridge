import {BridgeError} from "./policy.mjs";
// Bounded read-only deployment probe. No deployment, no writes to third-party sites.
export async function smokeCheck({base,token,source,expectedTitle,fetcher=fetch,mode="inert"}){
 const root=new URL(base);
 if(root.protocol!=="https:"||root.username||root.password||root.search||root.hash||root.pathname!=="/")throw Error("Use the exact HTTPS service origin.");
 const results=[];
 const check=(name,ok)=>{results.push({name,ok:!!ok});if(!ok)throw Error("FAILED: "+name);};
 const request=(path,opts={})=>fetcher(new URL(path,root),{...opts,redirect:"error",signal:AbortSignal.timeout(15000)});
 const health=await request("/health");check("health HTTP",health.status===200);const h=await health.json();
 check("service identity",h.service==="aibridge");
 check("browser off",h.browserEnabled===false);
 check("expected execution mode",h.executionEnabled===(mode==="read"));
 const admin=await request("/admin");check("admin closed",admin.status===404);
 const billing=await request("/billing-sandbox",{method:"POST"});check("sandbox inaccessible",billing.status===404);
 const init={jsonrpc:"2.0",id:1,method:"initialize",params:{protocolVersion:"2025-06-18",capabilities:{},clientInfo:{name:"aibridge-deployment-smoke",version:"1"}}};
 const headers={"content-type":"application/json",accept:"application/json, text/event-stream","mcp-protocol-version":"2025-06-18"};
 const rpc=(body,credential)=>request("/mcp",{method:"POST",headers:{...headers,...(credential?{authorization:"Bearer "+credential}:{})},body:JSON.stringify(body)});
 const missing=await rpc(init);check("anonymous denied",[401,503].includes(missing.status));
 if(mode==="inert"&&!token)return {ok:true,mode,results,liveReadVerified:false};
 if(!token||typeof token!=="string"||token.length>8192)throw Error("Invited access token required.");
 const bad=await rpc(init,"invalid-token");check("invalid token denied",bad.status===401);
 const meta=await request("/.well-known/oauth-protected-resource/mcp");check("resource metadata HTTP",meta.status===200);
 check("resource metadata exact audience",(await meta.json()).resource===new URL("/mcp",root).href);
 const readRpc=async(body)=>{const r=await rpc(body,token);check(body.method+" HTTP",r.status===200);const data=await r.json();check(body.method+" JSON-RPC",!data.error&&data.result!==undefined);return data.result;};
 const initialized=await readRpc(init);check("MCP server identity",initialized.serverInfo?.name==="aibridge");
 const list=await readRpc({jsonrpc:"2.0",id:2,method:"tools/list"});
 check("read-only tool set",list.tools?.map(x=>x.name).sort().join(",")==="extract_records,fetch_page,read_pages,usage_status");
 const call=async(id,name,args)=>(await readRpc({jsonrpc:"2.0",id,method:"tools/call",params:{name,arguments:args}})).structuredContent;
 const before=await call(3,"usage_status",{});check("usage response",before.status==="SUCCEEDED"&&Number.isSafeInteger(before.remainingReads));
 const denied=await call(4,"fetch_page",{url:"https://not-approved.invalid/",fields:["title"]});
 check("unsafe URL rejected",denied.status==="FAILED");
 const after=await call(5,"usage_status",{});check("denied request did not use read quota",after.remainingReads===before.remainingReads);
 if(mode==="read"){
  if(!source||!expectedTitle)throw Error("Owner-approved fixture URL and expected title required.");
  const result=await call(6,"fetch_page",{url:source,fields:["title"]});
  check("approved fixture fetched",result.status==="SUCCEEDED"&&result.pages?.[0]?.sourceUrl===source&&result.pages[0].data?.title===expectedTitle);
  const end=await call(7,"usage_status",{});check("one read consumed",end.remainingReads===before.remainingReads-1);
 }
 return {ok:true,mode,results,liveReadVerified:mode==="read"};
}
