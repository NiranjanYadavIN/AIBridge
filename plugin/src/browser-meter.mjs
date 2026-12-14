import {BridgeError} from "./policy.mjs";
export const BROWSER_LIMITS=Object.freeze({jobMs:30000,globalMs:480000,userMs:30000,maxWelcomeSeconds:600,maxWelcomeDays:90});
const day=ms=>new Date(ms).toISOString().slice(0,10);
const month=ms=>day(ms).slice(0,7);
const principalOK=p=>typeof p==="string"&&/^[a-f0-9]{64}$/.test(p);
export const initialBrowserState=()=>({daily:null,grants:{},active:null,halted:false,last:null});
export function browserStatus(state,p,now,beta){
  const s=state??initialBrowserState(),d=s.daily?.day===day(now)?s.daily:{total:0,users:{}};
  const g=s.grants[p],current=g&&g.expiresAt>now&&(g.frequency!=="monthly"||g.period===month(now));
  return {browserEnabled:beta.browserEnabled&&!s.halted,remainingDailyBrowserMs:Math.max(0,Math.min(beta.browserUserMs-(d.users[p]??0),beta.browserGlobalMs-d.total)),welcomeRemainingMs:current?Math.max(0,g.grantedMs-g.usedMs):0,browserBusy:!!s.active,browserHalted:s.halted};
}
// Upfront full slot debit; no refund or fake provider meter. An uncertain session retains the global lock across UTC rollover.
export function reserveBrowser(previous,p,jobId,now,beta,draft){
  if(!principalOK(p)||typeof jobId!=="string"||!/^[a-f0-9-]{36}$/.test(jobId)||!Number.isSafeInteger(now))throw new BridgeError("INVALID_REQUEST","Invalid browser reservation.");
  const s=structuredClone(previous??initialBrowserState());
  if(!beta.browserEnabled||s.halted)throw new BridgeError("BROWSER_DISABLED","Browser disabled or awaiting reconciliation.");
  if(s.active)throw new BridgeError("BROWSER_BUSY","Another browser reservation is unresolved.");
  const n=BROWSER_LIMITS.jobMs;
  if(day(now)!==day(now+n+10000))throw new BridgeError("DAY_BOUNDARY","Browser admission paused near UTC reset.");
  const daily=s.daily?.day===day(now)?s.daily:{day:day(now),total:0,users:{}};
  if(daily.total+n>beta.browserGlobalMs||(daily.users[p]??0)+n>beta.browserUserMs)throw new BridgeError("BROWSER_QUOTA","Daily browser budget exhausted.");
  // Beta grants are capped independently of commercial draft. Existing entitlement terms are immutable until expiry.
  let g=s.grants[p];
  if(!g||(g.frequency==="monthly"&&g.period!==month(now))){
    const ms=Math.min(draft.welcomeBrowserSeconds,BROWSER_LIMITS.maxWelcomeSeconds)*1000;
    const days=Math.min(draft.welcomeValidityDays,BROWSER_LIMITS.maxWelcomeDays);
    g={grantedMs:ms,usedMs:0,expiresAt:now+days*86400000,frequency:draft.welcomeFrequency,period:month(now)};
  }
  if(g.expiresAt<=now||g.usedMs+n>g.grantedMs)throw new BridgeError("WELCOME_EXHAUSTED","Welcome browser allowance exhausted.");
  if(!s.grants[p]&&Object.keys(s.grants).length>=15)throw new BridgeError("BROWSER_QUOTA","Private grant registry full.");
  g.usedMs+=n;s.grants[p]=g;
  daily.total+=n;daily.users[p]=(daily.users[p]??0)+n;s.daily=daily;
  s.active={id:jobId,principal:p,reservedMs:n,createdAt:now,sessionId:null};
  return s;
}
export function attachSession(previous,p,id,sessionId){
  const s=structuredClone(previous);if(s?.active?.id!==id||s.active.principal!==p||s.active.sessionId||typeof sessionId!=="string"||!sessionId||sessionId.length>256)throw new BridgeError("RESERVATION_CONFLICT","Browser reservation mismatch.");
  s.active.sessionId=sessionId;return s;
}
export function finishBrowser(previous,p,id,{closed,elapsedMs},now){
  const s=structuredClone(previous);if(s?.last?.id===id&&s.last.principal===p&&!s.active)return s;
  if(s?.active?.id!==id||s.active.principal!==p||typeof closed!=="boolean"||!Number.isSafeInteger(elapsedMs)||elapsedMs<0)throw new BridgeError("RESERVATION_CONFLICT","Browser reservation mismatch.");
  s.last={...s.active,closed,elapsedMs,finishedAt:now}; // wall time, not provider billing
  if(!closed||elapsedMs>s.active.reservedMs)s.halted=true;
  if(closed)s.active=null;
  return s;
}
