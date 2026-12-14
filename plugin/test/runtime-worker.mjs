export {BillingSandboxObject} from "../src/billing-sandbox.mjs";
import {extractProductRecords} from "../src/records.mjs";
import {handleAdmin} from "../src/admin.mjs";
// LOCAL TEST ENTRY ONLY. Never deploy this configuration; production main is src/index.mjs.
import {extractHtml} from "../src/lite.mjs";
import {quotaCall} from "../src/ledger.mjs";
import {handleMcp} from "../src/mcp.mjs";
export {QuotaLedger} from "../src/ledger.mjs";
const a="a".repeat(64),b="b".repeat(64);
export default {async fetch(request,env){
  const path=new URL(request.url).pathname;
  if(path==="/admin"||path.startsWith("/admin/"))return handleAdmin(request,env);
  if(path==="/billing-sandbox"){const stub=env.BILLING_SANDBOX.get(env.BILLING_SANDBOX.idFromName("local-fixture-only"));return stub.fetch("https://sandbox.internal/",{method:"POST",body:await request.text()});}
  if(path==="/rate"){try{return Response.json(await quotaCall(env,"request_admit",a));}catch(e){return Response.json({code:e.code},{status:429});}}
  if(path==="/session-test"){const input=await request.json();try{return Response.json(await quotaCall(env,input.op,input.p==="b"?b:a,undefined,input.extra));}catch(e){return Response.json({code:e.code},{status:409});}}
  if(path==="/ready")return new Response("ready");
  if(path==="/records"){
    const product={"@type":"Product",name:"Fixture widget",sku:"F1",url:"/widget",offers:{price:"99.00",priceCurrency:"INR"}};
    const html='<script type="application/ld+json">'+JSON.stringify({"@graph":[product,product]})+'</script><script type="application/ld+json">invalid</script>';
    return Response.json(await extractProductRecords(new TextEncoder().encode(html),"https://owner-domain.com/catalog",20));
  }
  if(path==="/parse"){
    const html="<title>Owner fixture</title>"+Array.from({length:21},(_,i)=>"<h2>Heading "+(i+1)+"</h2>").join("")+"<p>Actual static text.</p><a href='/other'>Other</a>";
    return Response.json(await extractHtml(new TextEncoder().encode(html),"https://owner-domain.com/page",["title","headings","text","links"]));
  }
  if(path==="/browser-meter"){const input=await request.json();try{return Response.json(await quotaCall(env,input.op,input.p==="b"?b:a,undefined,input.extra));}catch(e){return Response.json({code:e.code},{status:409});}}
  if(path==="/quota"){
    const p=new URL(request.url).searchParams.get("p")==="b"?b:a;
    try{return Response.json(await quotaCall(env,request.method==="POST"?"reserve":"status",p,1));}catch(e){return Response.json({code:e.code},{status:409});}
  }
  if(path==="/mcp"&&request.method==="POST")return handleMcp(request,env,b,await request.json());
  return new Response(null,{status:404});
}};
