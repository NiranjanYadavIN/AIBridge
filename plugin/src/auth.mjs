import {createRemoteJWKSet,jwtVerify} from "jose";
import {BridgeError, LIMITS} from "./policy.mjs";
export function authConfig(env){
  const {ISSUER:issuer,AUDIENCE:audience,JWKS_URL:jwks,RESOURCE_URL:resource,REQUIRED_SCOPE:scope}=env;
  let invites;try{invites=JSON.parse(env.INVITED_SUBJECTS_JSON??"[]");}catch{}
  if(![issuer,audience,jwks,resource,scope].every(x=>typeof x==="string"&&x.length>0)||audience!==resource||![issuer,jwks,resource].every(x=>{try{const u=new URL(x);return u.protocol==="https:"&&!u.username&&!u.password&&!u.hash&&!u.search;}catch{return false;}})||
     !Array.isArray(invites)||invites.length<1||invites.length>LIMITS.maxInvites||invites.some(x=>typeof x!=="string"||!x||x.length>256))throw new BridgeError("AUTH_NOT_CONFIGURED","Invite-only OAuth is not configured.");
  if(new URL(resource).pathname!=="/mcp"||new URL(resource).href!==resource||new URL(jwks).origin!==new URL(issuer).origin||new Set(invites).size!==invites.length||!/^[-A-Za-z0-9:._]{1,100}$/.test(scope))throw new BridgeError("AUTH_NOT_CONFIGURED","Invalid OAuth resource configuration.");
  return {issuer,audience,jwks,resource,scope,invites};
}
let cached;
export function resourceMetadata(env){const c=authConfig(env);return {resource:c.resource,authorization_servers:[c.issuer],scopes_supported:[c.scope],bearer_methods_supported:["header"]};}
export async function authenticate(request,env){
  const c=authConfig(env);
  if(new URL(request.url).origin+new URL(request.url).pathname!==c.resource)throw new BridgeError("UNAUTHORIZED","Incorrect resource URL.");
  const match=/^Bearer ([^\s]{1,8192})$/i.exec(request.headers.get("authorization")??"");
  if(!match)throw new BridgeError("UNAUTHORIZED","Valid OAuth access token required.");
  try{
    if(cached?.url!==c.jwks)cached={url:c.jwks,set:createRemoteJWKSet(new URL(c.jwks),{timeoutDuration:3000})};
    return await verifyInvitedToken(match[1],cached.set,c);
  }catch{throw new BridgeError("UNAUTHORIZED","Token invalid or subject not invited.");}
}

// Pure cryptographic verifier. The HTTP handler always supplies the configured remote JWKS.
export async function verifyInvitedToken(token,keys,c){
  const {payload}=await jwtVerify(token,keys,{issuer:c.issuer,audience:c.audience,algorithms:["RS256","ES256"],requiredClaims:["exp","sub","iat"],maxTokenAge:"1h"});
  if(typeof payload.sub!=="string"||!c.invites.includes(payload.sub)||typeof payload.scope!=="string"||!payload.scope.split(/\s+/).includes(c.scope))throw Error("denied");
  const digest=await crypto.subtle.digest("SHA-256",new TextEncoder().encode(c.issuer+"\0"+payload.sub));
  return Array.from(new Uint8Array(digest),b=>b.toString(16).padStart(2,"0")).join("");
}
