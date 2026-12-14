import {boundedBytes} from "./lite.mjs";
import {CompactEncrypt,compactDecrypt,base64url,createRemoteJWKSet,jwtVerify} from "jose";
import {BridgeError,safeError} from "./policy.mjs";
import {quotaCall} from "./ledger.mjs";
const enc=new TextEncoder(),dec=new TextDecoder();
const headers={"cache-control":"no-store","referrer-policy":"no-referrer","x-content-type-options":"nosniff","x-frame-options":"DENY","content-security-policy":"default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'"};
const random=()=>base64url.encode(crypto.getRandomValues(new Uint8Array(32)));
const hash=async text=>base64url.encode(new Uint8Array(await crypto.subtle.digest("SHA-256",enc.encode(text))));
function https(raw){const u=new URL(raw);if(u.protocol!=="https:"||u.username||u.password||u.hash||u.search)throw Error("Invalid endpoint");return u.href;}
export function accountConfig(env){
 try{
  if(env.ACCOUNT_ENABLED!=="true")throw Error("disabled");
  const origin=new URL(https(env.RESOURCE_URL)).origin;
  const issuer=env.ISSUER;https(issuer);
  const authorize=https(env.OIDC_AUTHORIZE_URL),token=https(env.OIDC_TOKEN_URL),jwks=https(env.JWKS_URL);
  const client=env.OIDC_CLIENT_ID,secret=env.OIDC_CLIENT_SECRET,key=base64url.decode(env.ACCOUNT_COOKIE_KEY||"");
  const invites=JSON.parse(env.INVITED_SUBJECTS_JSON||"[]");
  if(!client||!secret||key.length!==32||!Array.isArray(invites)||!invites.length||invites.length>15||invites.some(x=>typeof x!=="string"||!x)||![authorize,token,jwks].every(x=>new URL(x).origin===new URL(issuer).origin))throw Error("configuration");
  return {origin,issuer,authorize,token,jwks,client,secret,key,invites,callback:origin+"/account/callback"};
 }catch{throw new BridgeError("ACCOUNT_NOT_CONFIGURED","Invited sign-in is not configured.");}
}
export async function seal(value,key){return new CompactEncrypt(enc.encode(JSON.stringify(value))).setProtectedHeader({alg:"dir",enc:"A256GCM"}).encrypt(key);}
export async function unseal(value,key,kind,now=Date.now()){
 try{if(typeof value!=="string"||value.length>3500)throw Error();const {plaintext}=await compactDecrypt(value,key,{keyManagementAlgorithms:["dir"],contentEncryptionAlgorithms:["A256GCM"]});const v=JSON.parse(dec.decode(plaintext));if(v.kind!==kind||!Number.isSafeInteger(v.exp)||v.exp<=now)throw Error();return v;}catch{throw new BridgeError("SESSION_INVALID","Sign-in expired or invalid.");}
}
const cookie=(name,value,max)=>name+"="+value+"; Max-Age="+max+"; Path=/; Secure; HttpOnly; SameSite=Lax";
const readCookie=(r,name)=>{const matches=(r.headers.get("cookie")||"").split(";").map(x=>x.trim()).filter(x=>x.startsWith(name+"="));return matches.length===1?matches[0].slice(name.length+1):null;};
const STATE="__Host-aibridge-state",SESSION="__Host-aibridge-session";
export async function createLogin(c,now=Date.now()){
 const flow={kind:"state",issuer:c.issuer,client:c.client,state:random(),nonce:random(),verifier:random(),exp:now+300000};
 const u=new URL(c.authorize);u.search=new URLSearchParams({response_type:"code",client_id:c.client,redirect_uri:c.callback,scope:"openid",state:flow.state,nonce:flow.nonce,code_challenge:await hash(flow.verifier),code_challenge_method:"S256"}).toString();
 return {url:u.href,flow,cookie:cookie(STATE,await seal(flow,c.key),300)};
}
export async function verifyIdentity(token,key,c,flow){
 const {payload}=await jwtVerify(token,key,{issuer:c.issuer,audience:c.client,algorithms:["RS256","ES256"],requiredClaims:["exp","iat","sub","nonce"],maxTokenAge:"5m"});
 if(payload.nonce!==flow.nonce||!c.invites.includes(payload.sub)||(Array.isArray(payload.aud)&&payload.aud.length>1&&payload.azp!==c.client)||(payload.azp!==undefined&&payload.azp!==c.client))throw new BridgeError("UNAUTHORIZED","Identity is not invited or invalid.");
 const digest=await crypto.subtle.digest("SHA-256",enc.encode(c.issuer+"\0"+payload.sub));
 return {principal:Array.from(new Uint8Array(digest),b=>b.toString(16).padStart(2,"0")).join(""),sub:payload.sub,identityExp:payload.exp*1000};
}
const redirect=(location,cookies=[])=>{const h=new Headers({...headers,location});for(const c of cookies)h.append("set-cookie",c);return new Response(null,{status:303,headers:h});};
const page=(body,status=200)=>new Response('<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>AIBridge account</title><style>body{font:16px system-ui,sans-serif;max-width:640px;margin:auto;padding:24px;background:#f6f8fc;color:#172033}section{background:white;border:1px solid #dce2ea;border-radius:16px;padding:20px}a,button{font:inherit;color:#174e99}dl{display:grid;grid-template-columns:1fr auto;gap:12px}dd{margin:0;font-weight:600}p{line-height:1.6}</style><a href="/">AIBridge</a><h1>My account</h1><section>'+body+'</section></html>',{status,headers:{...headers,"content-type":"text/html; charset=utf-8","x-robots-tag":"noindex, nofollow"}});
const json=(v,status)=>Response.json(v,{status,headers});
export async function handleAccount(req,env,{fetcher=fetch,meter=quotaCall,keySet}={}){
 if(env.ACCOUNT_ENABLED!=="true")return json({error:"NOT_FOUND"},404);
 let c;try{c=accountConfig(env);}catch(e){return json({error:safeError(e)},503);}
 const u=new URL(req.url);
 if(u.origin!==c.origin||(req.headers.has("origin")&&req.headers.get("origin")!==c.origin))return json({error:"ORIGIN_NOT_ALLOWED"},403);
 try{
  if(u.pathname==="/account/login"&&req.method==="GET"){const login=await createLogin(c);return redirect(login.url,[login.cookie]);}
  if(u.pathname==="/account/callback"&&req.method==="GET"){
   const flow=await unseal(readCookie(req,STATE),c.key,"state");
   if(flow.issuer!==c.issuer||flow.client!==c.client)throw new BridgeError("LOGIN_INVALID","Sign-in configuration changed.");
   if(u.searchParams.getAll("state").length!==1||u.searchParams.get("state")!==flow.state||u.searchParams.has("error")||u.searchParams.getAll("code").length!==1)throw new BridgeError("LOGIN_INVALID","Sign-in response invalid.");
   const code=u.searchParams.get("code");if(!code||code.length>2048)throw new BridgeError("LOGIN_INVALID","Sign-in response invalid.");
   await meter(env,"account_consume_state",undefined,undefined,{stateId:await hash(flow.state),exp:flow.exp});
   const r=await fetcher(c.token,{method:"POST",redirect:"error",signal:AbortSignal.timeout(8000),headers:{"content-type":"application/x-www-form-urlencoded",accept:"application/json"},body:new URLSearchParams({grant_type:"authorization_code",code,redirect_uri:c.callback,client_id:c.client,client_secret:c.secret,code_verifier:flow.verifier})});
   if(!r.ok)throw new BridgeError("LOGIN_FAILED","Identity provider did not complete sign-in.");
   const data=JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(await boundedBytes(r.body,65536)));if(typeof data.id_token!=="string"||data.id_token.length>8192)throw new BridgeError("LOGIN_FAILED","Missing identity token.");
   const identity=await verifyIdentity(data.id_token,keySet??createRemoteJWKSet(new URL(c.jwks),{timeoutDuration:3000}),c,flow);
   const exp=Math.min(Date.now()+900000,identity.identityExp);
   const sessionId=random();
   await meter(env,"account_create_session",identity.principal,undefined,{sessionId,exp});
   return redirect("/account",[cookie(STATE,"",0),cookie(SESSION,await seal({kind:"session",issuer:c.issuer,client:c.client,principal:identity.principal,sub:identity.sub,sessionId,exp},c.key),Math.max(0,Math.floor((exp-Date.now())/1000)))]);
  }
  if(u.pathname==="/account/logout"&&req.method==="POST"){
   if(req.headers.get("origin")!==c.origin)return json({error:"ORIGIN_NOT_ALLOWED"},403);
   let s;try{s=await unseal(readCookie(req,SESSION),c.key,"session");}catch{}
   if(s&&s.issuer===c.issuer&&s.client===c.client&&s.sessionId)await meter(env,"account_revoke_session",s.principal,undefined,{sessionId:s.sessionId});
   return redirect("/account",[cookie(SESSION,"",0),cookie(STATE,"",0)]);
  }
  if(u.pathname!=="/account"||req.method!=="GET")return json({error:"NOT_FOUND"},404);
  let session;try{session=await unseal(readCookie(req,SESSION),c.key,"session");if(session.issuer!==c.issuer||session.client!==c.client||!c.invites.includes(session.sub)||!/^[a-f0-9]{64}$/.test(session.principal))throw Error();}catch{return page('<p>Private beta · invited accounts only.</p><a href="/account/login">Sign in with identity provider</a>');}
  if(!session.sessionId||!(await meter(env,"account_check_session",session.principal,undefined,{sessionId:session.sessionId})).valid)return page('<p>Session ended. Please sign in again.</p><a href="/account/login">Sign in with identity provider</a>');
  const d=await meter(env,"status",session.principal);
  const n=x=>Number.isSafeInteger(x)&&x>=0?String(x):"Unavailable";
  return page('<h2>Free allowance</h2><dl><dt>Remaining webpage reads</dt><dd>'+n(d.remainingReads)+'</dd><dt>Browser</dt><dd>'+(d.browserEnabled?"Enabled":"Disabled")+'</dd><dt>Daily browser seconds remaining</dt><dd>'+(d.browserEnabled?n(Math.floor(d.remainingDailyBrowserMs/1000)):"Unavailable")+'</dd><dt>Welcome seconds remaining</dt><dd>'+(d.browserEnabled?n(Math.floor(d.welcomeRemainingMs/1000)):"Unavailable")+'</dd></dl><p>No checkout or paid balance in private beta.</p><form method="post" action="/account/logout"><button type="submit">Sign out</button></form>');
 }catch{return page('<p>Sign-in or account service unavailable. No changes were made.</p><a href="/account">Return to account</a>',400);}
}
