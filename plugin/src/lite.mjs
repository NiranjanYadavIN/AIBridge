import {BridgeError,LIMITS,exactHttps} from "./policy.mjs";
export async function boundedBytes(stream,cap){
  if(!stream)return new Uint8Array();
  const reader=stream.getReader(), chunks=[];let size=0;
  try{
    while(true){const {done,value}=await reader.read();if(done)break;size+=value.byteLength;if(size>cap){await reader.cancel();throw new BridgeError("BODY_LIMIT","Page exceeds response size limit.");}chunks.push(value);}
  }finally{reader.releaseLock();}
  const out=new Uint8Array(size);let offset=0;for(const chunk of chunks){out.set(chunk,offset);offset+=chunk.byteLength;}return out;
}
const clean=s=>s.replace(/\s+/gu," ").trim();
// Worker runtime parser; no browser/JS evaluation. Text is static markup, not rendered visibility.
export async function extractHtml(bytes,url,fields,Rewriter=globalThis.HTMLRewriter){
  if(!Rewriter)throw new BridgeError("PARSER_UNAVAILABLE","HTML parser unavailable.");
  let title="",text="",headings=[],links=[],truncated=false,currentHeading=null;
  const append=(old,chunk,cap)=>{if(old.length+chunk.length>cap)truncated=true;return (old+chunk).slice(0,cap);};
  const rw=new Rewriter();
  if(fields.includes("title"))rw.on("title",{text(t){title=append(title,t.text,512);}});
  if(fields.includes("headings"))rw.on("h1,h2,h3",{element(e){currentHeading=null;if(headings.length>=20){truncated=true;return;}const row={level:e.tagName,text:""};headings.push(row);currentHeading=row;},text(t){if(currentHeading)currentHeading.text=append(currentHeading.text,t.text,200);}});
  if(fields.includes("text"))rw.on("p,li",{text(t){text=append(text,t.text+(t.lastInTextNode?" ":""),LIMITS.maxText);}});
  if(fields.includes("links"))rw.on("a[href]",{element(e){if(links.length>=20){truncated=true;return;}try{const u=new URL(e.getAttribute("href"),url);if(u.origin===new URL(url).origin){const href=exactHttps(u.href);if(!links.includes(href))links.push(href);}}catch{}}});
  // Consume the transform so all callbacks run. Source already bounded.
  await rw.transform(new Response(bytes,{headers:{"content-type":"text/html; charset=utf-8"}})).arrayBuffer();
  const data={};
  if(fields.includes("title"))data.title=clean(title);
  if(fields.includes("headings"))data.headings=headings.map(x=>({...x,text:clean(x.text)})).filter(x=>x.text);
  if(fields.includes("text"))data.text=clean(text);
  if(fields.includes("links"))data.links=links;
  if(!Object.values(data).some(x=>x.length>0))throw new BridgeError("NO_CONTENT","No requested static content found.");
  // Cap output, including escaped text and links; drop only whole link/heading records.
  while(new TextEncoder().encode(JSON.stringify(data)).length>12000){
    truncated=true;
    if(data.links?.length)data.links.pop();
    else if(data.headings?.length)data.headings.pop();
    else if(data.text?.length)data.text=data.text.slice(0,Math.floor(data.text.length/2));
    else throw new BridgeError("OUTPUT_LIMIT","Result too large.");
  }
  return {data,truncated};
}
export async function fetchPage(url,fields,{fetcher=fetch,extract=extractHtml}={}){
  const start=Date.now();const signal=AbortSignal.timeout(LIMITS.timeoutMs);
  let response;
  try{response=await fetcher(url,{method:"GET",redirect:"manual",signal,headers:{accept:"text/html,application/xhtml+xml","user-agent":"AIBridge/0.1 (authorized read-only)"},cache:"no-store"});}catch{throw new BridgeError("FETCH_FAILED","Page request failed or timed out.");}
  if(response.redirected||(response.url&&response.url!==url)){await response.body?.cancel();throw new BridgeError("BLOCKED_REDIRECT","Response URL does not match the authorized page.");}
  if(response.status>=300&&response.status<400){await response.body?.cancel();throw new BridgeError("BLOCKED_REDIRECT","Redirects are not followed.");}
  if(!response.ok){await response.body?.cancel();throw new BridgeError("HTTP_ERROR","Origin returned HTTP "+response.status+".");}
  if(!/^text\/html(?:;|$)/i.test(response.headers.get("content-type")??"")){await response.body?.cancel();throw new BridgeError("UNSUPPORTED_CONTENT","Only HTML pages are supported.");}
  const declared=Number(response.headers.get("content-length"));if(declared>LIMITS.maxBody){await response.body?.cancel();throw new BridgeError("BODY_LIMIT","Page exceeds response size limit.");}
  let bytes;try{bytes=await boundedBytes(response.body,LIMITS.maxBody);}catch(e){if(e instanceof BridgeError)throw e;throw new BridgeError("FETCH_FAILED","Response interrupted.");}
  const parsed=await extract(bytes,url,fields);
  return {status:"SUCCEEDED",engine:"LITE",sourceUrl:url,finalUrl:url,observedAt:new Date().toISOString(),durationMs:Date.now()-start,usage:{readAttempts:1,browserMs:0,bytes:bytes.length},...parsed};
}
