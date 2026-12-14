import {quotaCall} from "./ledger.mjs";
import {handleAccount} from "./account.mjs";
import {siteResponse} from "./site.mjs";
import {handleAdmin} from "./admin.mjs";
import {authenticate,resourceMetadata} from "./auth.mjs";
import {boundedBytes} from "./lite.mjs";
import {handleMcp} from "./mcp.mjs";
import {BridgeError,LIMITS,safeError} from "./policy.mjs";
export {QuotaLedger} from "./ledger.mjs";
const headers={"cache-control":"no-store","x-content-type-options":"nosniff","referrer-policy":"no-referrer","x-frame-options":"DENY","strict-transport-security":"max-age=31536000"};
const json=(v,status=200,extra={})=>Response.json(v,{status,headers:{...headers,...extra}});
// The production export always uses real authentication and quota bindings.
export async function handleRequest(request,env,{auth=authenticate,admit=quotaCall,mcp=handleMcp}={}){
  const u=new URL(request.url);
  if(env.RESOURCE_URL){try{if(u.origin!==new URL(env.RESOURCE_URL).origin)return json({error:"HOST_NOT_ALLOWED"},403);}catch{return json({error:"CONFIG_ERROR"},503);}}
  if(u.pathname==="/account"||u.pathname.startsWith("/account/"))return handleAccount(request,env);
  if(u.pathname==="/admin"||u.pathname.startsWith("/admin/"))return handleAdmin(request,env);
  if(request.method==="GET"){const page=siteResponse(u.pathname);if(page)return page;}
  if(u.pathname==="/health"&&request.method==="GET")return json({service:"aibridge",version:"0.1.0",mode:"private-development",browserEnabled:false,executionEnabled:env.EXECUTION_ENABLED==="true"});
  if(u.pathname==="/.well-known/oauth-protected-resource/mcp"&&request.method==="GET"){
    try{return json(resourceMetadata(env));}catch(e){return json({error:safeError(e)},503);}
  }
  if(u.pathname!=="/mcp")return json({error:"NOT_FOUND"},404);
  if(request.headers.has("origin"))return json({error:"ORIGIN_NOT_ALLOWED"},403); // server-to-server only
  if(request.method!=="POST")return json({error:"METHOD_NOT_ALLOWED"},405,{allow:"POST"});
  let principal;
  try{principal=await auth(request,env);}catch(e){
    if(e instanceof BridgeError&&e.code==="AUTH_NOT_CONFIGURED")return json({error:safeError(e)},503);
    return json({error:safeError(e)},401,{"www-authenticate":'Bearer resource_metadata="'+u.origin+'/.well-known/oauth-protected-resource/mcp"'});
  }
  try{
    await admit(env,"request_admit",principal);
  }catch(e){return json({error:safeError(e)},e.code==="RATE_LIMIT"?429:503,e.code==="RATE_LIMIT"?{"retry-after":"60"}:{});}
  try{
    if(!/^application\/json(?:;|$)/i.test(request.headers.get("content-type")??""))return json({error:"UNSUPPORTED_MEDIA_TYPE"},415);
    const body=JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(await boundedBytes(request.body,LIMITS.maxToolInput)));
    if(!body||typeof body!=="object"||Array.isArray(body))return json({error:"INVALID_REQUEST"},400);
    return await mcp(request,env,principal,body);
  }catch(e){return json({error:safeError(e)},400);}
}
export default {fetch(request,env){return handleRequest(request,env);}};
