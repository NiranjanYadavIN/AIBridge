import {BridgeError,authorizePages,registry,safeError,LIMITS,exactHttps} from "./policy.mjs";
import {quotaCall} from "./ledger.mjs";
const EVAL_EXPRESSION=`(() => ({url:location.href,title:document.title.slice(0,512),headings:Array.from(document.querySelectorAll('h1,h2,h3')).slice(0,20).map(e=>({level:e.tagName.toLowerCase(),text:e.innerText.slice(0,200)})),text:(document.body?.innerText||'').slice(0,4000),links:Array.from(document.querySelectorAll('a[href]')).slice(0,20).map(e=>e.href.slice(0,1024)),ready:document.readyState}))()`;
export function deadline(promise,ms){return new Promise((resolve,reject)=>{const timer=setTimeout(()=>reject(new BridgeError("BROWSER_TIMEOUT","Browser operation timed out.")),ms);Promise.resolve(promise).then(v=>{clearTimeout(timer);resolve(v);},e=>{clearTimeout(timer);reject(e);});});}
let nextCdpId=0;
export function cdp(socket){
  return (method,params={},ms=3000)=>new Promise((resolve,reject)=>{
    const seq=++nextCdpId;const cleanup=()=>{clearTimeout(timer);socket.removeEventListener("message",onMessage);socket.removeEventListener("close",onClose);};
    const onClose=()=>{cleanup();reject(new BridgeError("BROWSER_DISCONNECTED","Browser disconnected."));};
    const onMessage=event=>{let m;try{m=JSON.parse(String(event.data));}catch{return;}if(m.id!==seq)return;cleanup();if(m.error)reject(new BridgeError("CDP_ERROR","Browser command failed."));else resolve(m.result);};
    const timer=setTimeout(()=>{cleanup();reject(new BridgeError("BROWSER_TIMEOUT","Browser command timed out."));},ms);
    socket.addEventListener("message",onMessage);socket.addEventListener("close",onClose);
    try{socket.send(JSON.stringify({id:seq,method,params}));}catch(e){cleanup();reject(e);}
  });
}
// No arbitrary JS, browser navigation, user-controlled headers, cookies or raw CDP exposed.
// This adapter is intentionally gated off in production; verify guardrails and actual provider cleanup first.
export async function renderPage(env,p,url,fields,{meter=quotaCall,now=Date.now,afterReady}={}){
  if(env.EXECUTION_ENABLED!=="true"||env.BROWSER_VERIFIED!=="true"||!env.BROWSER)throw new BridgeError("BROWSER_DISABLED","Browser provider is not verified.");
  const approved=authorizePages([url],registry(env.APPROVED_SOURCES_JSON))[0];
  const jobId=crypto.randomUUID(),start=now();let sessionId=null,socket=null,closed=false,result,error;
  await meter(env,"browser_reserve",p,undefined,{jobId});
  try{
    // Timeout can leave an unknown session; full slot remains charged and admission halted.
    const session=await deadline(env.BROWSER.acquire({keepAlive:10000,recording:false,targets:true,guardrails:{allowedDomains:[new URL(approved).hostname]}}),6000);
    sessionId=session.sessionId;
    if(typeof sessionId!=="string"||!sessionId)throw new BridgeError("BROWSER_PROVIDER","No session ID returned.");
    await deadline(meter(env,"browser_attach",p,undefined,{jobId,sessionId}),2000);
    const target=session.targets?.find(t=>t.type==="page"&&t.url==="about:blank");
    if(!target)throw new BridgeError("BROWSER_PROVIDER","No fresh blank target.");
    const connection=await deadline(env.BROWSER.connectSession(sessionId,{targetId:target.targetId}),3000);
    const res=await deadline(connection.webSocket.fetch("https://browser-binding.invalid",{headers:{Upgrade:"websocket"}}),3000);
    socket=res.webSocket;if(!socket)throw new BridgeError("BROWSER_PROVIDER","No browser connection.");
    socket.accept();const call=cdp(socket);
    const nav=await call("Page.navigate",{url:approved},3000);if(nav?.errorText)throw new BridgeError("NAVIGATION_FAILED","Navigation failed.");
    let data;
    for(let i=0;i<4&&now()-start<20000;i++){
      const out=await call("Runtime.evaluate",{expression:EVAL_EXPRESSION,returnByValue:true},1500);
      if(out.exceptionDetails)throw new BridgeError("RENDER_FAILED","Page extraction failed.");
      data=out.result?.value;
      if(data?.url===approved&&data.ready==="complete")break;
      data=null;await new Promise(r=>setTimeout(r,200));
    }
    if(!data||data.url!==approved)throw new BridgeError("RENDER_FAILED","Exact approved page was not ready.");
    // Internal hook for the isolated browser integration harness; never accepted from MCP input.
    const interaction=afterReady?await afterReady(call,{deadlineAt:start+22000}):undefined;
    const output={};
    for(const f of fields)if(f==="links"){output.links=(Array.isArray(data.links)?data.links:[]).filter(h=>{try{return new URL(exactHttps(h)).origin===new URL(approved).origin;}catch{return false;}});}else if(["title","text","headings"].includes(f))output[f]=data[f];
    if(!Object.values(output).some(x=>x?.length))throw new BridgeError("NO_CONTENT","No requested rendered content.");
    if(new TextEncoder().encode(JSON.stringify(output)).length>12000)throw new BridgeError("OUTPUT_LIMIT","Rendered result too large; select fewer fields.");
    result={status:"SUCCEEDED",engine:"RENDER",sourceUrl:approved,finalUrl:approved,observedAt:new Date(now()).toISOString(),data:output,...(interaction?{interaction}:{})};
  }catch(e){error=safeError(e);}
  finally{
    try{socket?.close();}catch{}
    if(sessionId){try{const end=await deadline(env.BROWSER.closeSession(sessionId),4000);closed=end?.status==="closed"||end?.state==="closed";}catch{}}
    const elapsedMs=Math.max(0,now()-start);
    // No confirmed closure or overrun: persistent halt. Failure to settle leaves durable active lock.
    await meter(env,"browser_finish",p,undefined,{jobId,closed,elapsedMs});
    if(!closed||elapsedMs>30000)throw new BridgeError("BROWSER_RECONCILIATION","Browser closure or time limit uncertain; future sessions paused.");
    if(result)result.usage={reservedBrowserMs:30000,wallTimeMs:elapsedMs,providerBilledMs:null};
  }
  if(error)throw new BridgeError(error.code,error.message);
  return result;
}
