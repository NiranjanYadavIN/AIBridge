import {BridgeError,exactHttps} from "./policy.mjs";
import {fetchPage} from "./lite.mjs";
export const PROFILES=["product_jsonld"];
const MAX_SCRIPT=32768,MAX_SCRIPTS=8,MAX_VISITED=300;
const text=(v,n)=>typeof v==="string"?v.replace(/\s+/gu," ").trim().slice(0,n):null;
const price=v=>typeof v==="number"&&Number.isFinite(v)&&v>=0?String(v):typeof v==="string"&&/^\d{1,12}(?:\.\d{1,6})?$/.test(v)?v:null;
const currency=v=>typeof v==="string"&&/^[A-Z]{3}$/.test(v)?v:null;
function sameOrigin(v,source){
 if(typeof v!=="string"||v.length>1024)return null;
 try{const u=new URL(v,source);return u.origin===new URL(source).origin?exactHttps(u.href):null;}catch{return null;}
}
export function productRecords(documents,source,limit){
 if(!Number.isSafeInteger(limit)||limit<1||limit>20)throw new BridgeError("INVALID_REQUEST","Record limit must be 1–20.");
 const records=[],seen=new Set();let visited=0,truncated=false;
 const queue=documents.slice();
 while(queue.length){
   if(++visited>MAX_VISITED){truncated=true;break;}
   const value=queue.shift();
   if(Array.isArray(value)){queue.push(...value.slice(0,MAX_VISITED));if(value.length>MAX_VISITED)truncated=true;continue;}
   if(!value||typeof value!=="object")continue;
   const types=Array.isArray(value["@type"])?value["@type"]:[value["@type"]];
   if(types.some(t=>t==="Product"||t==="https://schema.org/Product"||t==="http://schema.org/Product")){
     const name=text(value.name,200);
     if(name){
       const offer=Array.isArray(value.offers)?value.offers[0]:value.offers;
       const row={name,sku:text(value.sku,100),url:sameOrigin(value.url,source),price:price(offer?.price),currency:currency(offer?.priceCurrency)};
       const key=JSON.stringify(row);
       if(!seen.has(key)){seen.add(key);if(records.length>=limit){truncated=true;break;}records.push(row);}
     }
   }
   for(const k of ["@graph","mainEntity","itemListElement","item"]){if(value[k]&&typeof value[k]==="object")queue.push(value[k]);}
 }
 return {records,truncated};
}
export async function extractProductRecords(bytes,source,limit,Rewriter=globalThis.HTMLRewriter){
 if(!Rewriter)throw new BridgeError("PARSER_UNAVAILABLE","HTML parser unavailable.");
 let scripts=[],current=null,truncated=false;
 const rw=new Rewriter().on('script[type="application/ld+json"]',{
   element(e){current=null;if(scripts.length>=MAX_SCRIPTS){truncated=true;return;}current={body:"",overflow:false};scripts.push(current);},
   text(t){if(!current||current.overflow)return;if(current.body.length+t.text.length>MAX_SCRIPT){current.overflow=true;current.body="";truncated=true;}else current.body+=t.text;}
 });
 await rw.transform(new Response(bytes,{headers:{"content-type":"text/html; charset=utf-8"}})).arrayBuffer();
 const documents=[];let invalidScripts=0;
 for(const s of scripts){if(s.overflow){invalidScripts++;continue;}try{documents.push(JSON.parse(s.body));}catch{invalidScripts++;}}
 const out=productRecords(documents,source,limit);
 if(!out.records.length)throw new BridgeError("NO_RECORDS","No named product records found in approved page JSON-LD.");
 while(new TextEncoder().encode(JSON.stringify(out.records)).length>12000){out.records.pop();out.truncated=true;}
 return {data:{profile:"product_jsonld",records:out.records,invalidScripts},truncated:truncated||out.truncated};
}
export async function fetchRecords(url,profile,limit,options={}){
 if(!PROFILES.includes(profile))throw new BridgeError("INVALID_PROFILE","Unsupported extraction profile.");
 return fetchPage(url,[],{...options,extract:(bytes,source)=>extractProductRecords(bytes,source,limit)});
}
