import {BridgeError} from "./policy.mjs";
const validId=v=>typeof v==="string"&&/^[A-Za-z0-9_-]{43}$/.test(v);
const validPrincipal=v=>typeof v==="string"&&/^[a-f0-9]{64}$/.test(v);
const fail=(code,message)=>{throw new BridgeError(code,message);};
// Bounded, authoritative website session state. Expired records are removed on mutation.
// No access tokens, identity tokens or authorization codes stored.
export function accountTransition(previous,op,input,now=Date.now()){
 if(!Number.isSafeInteger(now)||now<0)fail("INVALID_TIME","Invalid session time.");
 const s=structuredClone(previous??{usedStates:{},sessions:{}});
 for(const [k,v] of Object.entries(s.usedStates))if(v<=now)delete s.usedStates[k];
 for(const [k,v] of Object.entries(s.sessions))if(v.exp<=now)delete s.sessions[k];
 const {principal,sessionId,stateId,exp}=input;
 if(op==="account_consume_state"){
  if(!validId(stateId)||!Number.isSafeInteger(exp)||exp<=now||exp>now+300000)fail("LOGIN_INVALID","Login state invalid or expired.");
  if(Object.hasOwn(s.usedStates,stateId))fail("LOGIN_REPLAY","Login state already consumed.");
  if(Object.keys(s.usedStates).length>=300)fail("ACCOUNT_BUSY","Too many sign-in attempts. Retry later.");
  s.usedStates[stateId]=exp;return {state:s,valid:true};
 }
 if(!validPrincipal(principal)||!validId(sessionId))fail("SESSION_INVALID","Invalid session.");
 const old=s.sessions[principal];
 if(op==="account_create_session"){
  if(!Number.isSafeInteger(exp)||exp<=now||exp>now+900000)fail("SESSION_INVALID","Invalid session expiration.");
  if(!old&&Object.keys(s.sessions).length>=15)fail("ACCOUNT_BUSY","Private session capacity reached.");
  s.sessions[principal]={id:sessionId,exp};return {state:s,valid:true};
 }
 if(op==="account_check_session")return {state:s,valid:old?.id===sessionId&&old.exp>now};
 if(op==="account_revoke_session"){
  if(old?.id===sessionId)delete s.sessions[principal];
  return {state:s,valid:true};
 }
 fail("INVALID_OPERATION","Unknown session operation.");
}
