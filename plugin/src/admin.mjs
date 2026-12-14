import {boundedBytes} from "./lite.mjs";
import {quotaCall} from "./ledger.mjs";
import {safeError,BridgeError} from "./policy.mjs";
import {adminHtml,adminScript} from "./admin-ui.mjs";
const headers={"cache-control":"no-store","x-content-type-options":"nosniff","referrer-policy":"no-referrer","x-frame-options":"DENY","content-security-policy":"default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"};
const json=(data,status=200)=>Response.json(data,{status,headers});
async function authorized(req,env){
  const secret=env.ADMIN_TOKEN;
  if(typeof secret!=="string"||secret.length<32||secret.length>256)return false;
  const token=/^Bearer ([^\s]{32,256})$/.exec(req.headers.get("authorization")??"")?.[1];
  if(!token)return false;
  const hash=async v=>new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(v)));
  const [a,b]=await Promise.all([hash(secret),hash(token)]);let diff=0;for(let i=0;i<a.length;i++)diff|=a[i]^b[i];return diff===0;
}
// Separate operator secret, not MCP OAuth/user scopes. No cookie/session persistence.
export async function handleAdmin(req,env){
  if(env.ADMIN_ENABLED!=="true"||typeof env.ADMIN_TOKEN!=="string"||env.ADMIN_TOKEN.length<32||env.ADMIN_TOKEN.length>256)return json({error:"NOT_FOUND"},404);
  const u=new URL(req.url);
  if(req.headers.has("origin")&&req.headers.get("origin")!==u.origin)return json({error:"ORIGIN_NOT_ALLOWED"},403);
  if(req.method==="GET"&&u.pathname==="/admin")return new Response(adminHtml,{headers:{...headers,"content-type":"text/html; charset=utf-8"}});
  if(req.method==="GET"&&u.pathname==="/admin/app.js")return new Response(adminScript,{headers:{...headers,"content-type":"text/javascript; charset=utf-8"}});
  if(u.pathname!=="/admin/api/settings")return json({error:"NOT_FOUND"},404);
  if(!await authorized(req,env))return json({error:"UNAUTHORIZED"},401);
  try{
    if(req.method==="GET")return json(await quotaCall(env,"admin_get"));
    if(req.method!=="PUT")return json({error:"METHOD_NOT_ALLOWED"},405);
    if(!/^application\/json(?:;|$)/i.test(req.headers.get("content-type")??""))return json({error:"UNSUPPORTED_MEDIA_TYPE"},415);
    const body=JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(await boundedBytes(req.body,16384)));
    if(!body||Object.keys(body).sort().join(",")!=="expectedVersion,settings"||!Number.isSafeInteger(body.expectedVersion))throw new BridgeError("INVALID_SETTINGS","Expected version and complete settings required.");
    return json(await quotaCall(env,"admin_save",undefined,undefined,body));
  }catch(e){return json({error:safeError(e)},e.code==="VERSION_CONFLICT"?409:e.code==="QUOTA_UNAVAILABLE"?503:400);}
}
