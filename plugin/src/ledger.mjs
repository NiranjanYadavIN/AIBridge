import {accountTransition} from "./sessions.mjs";
import {admitRequest} from "./rate.mjs";
import {browserStatus,reserveBrowser,attachSession,finishBrowser} from "./browser-meter.mjs";
import {LIMITS, BridgeError} from "./policy.mjs";
import {readSettings,updateSettings,defaults} from "./settings.mjs";
export function utcDay(now=Date.now()){return new Date(now).toISOString().slice(0,10);}
// Upfront non-refundable free quota for attempted reads. No monetary charges or paid work.
export function reserveReads(previous, principal, count, day, beta=defaults().beta) {
  if(typeof principal!=="string"||!/^[a-f0-9]{64}$/.test(principal)||!Number.isSafeInteger(count)||count<1||count>LIMITS.maxPages) throw new BridgeError("INVALID_REQUEST","Invalid reservation.");
  const state=previous?.day===day ? previous : {day,total:0,users:{}};
  const used=state.users[principal]??0;
  if(!Number.isSafeInteger(state.total)||state.total<0||!Number.isSafeInteger(used)||used<0) throw new BridgeError("QUOTA_UNAVAILABLE","Invalid quota state.");
  if(!beta.readsEnabled)throw new BridgeError("EXECUTION_DISABLED","Reads disabled by administrator.");
  if(state.total+count>beta.globalReads||used+count>beta.userReads) throw new BridgeError("QUOTA_EXCEEDED","Daily free read budget exhausted.");
  return {day,total:state.total+count,users:{...state.users,[principal]:used+count}};
}
export function quotaStatus(state, principal, day, beta=defaults().beta) {
  const current=state?.day===day?state:{total:0,users:{}};
  return {day,remainingReads:beta.readsEnabled?Math.max(0,Math.min(beta.userReads-(current.users[principal]??0),beta.globalReads-current.total)):0,browserEnabled:false};
}
// The single named DO is authoritative; all user/global updates share one transaction.
// Storage transaction callback may retry, so it performs no network operations.
export class QuotaLedger {
  constructor(ctx,env){this.ctx=ctx;this.env=env;}
  async fetch(request){
    try{
      if(request.method!=="POST")return new Response(null,{status:405});
      const {op,principal,count,expectedVersion,settings,jobId,sessionId,closed,elapsedMs,stateId,exp}=await request.json();
      if(["account_consume_state","account_create_session","account_check_session","account_revoke_session"].includes(op)){
        if(this.env.ACCOUNT_ENABLED!=="true")throw new BridgeError("ACCOUNT_DISABLED","Account service disabled.");
        const result=await this.ctx.storage.transaction(async txn=>{
          const next=accountTransition(await txn.get("accountSessions"),op,{principal,sessionId,stateId,exp},Date.now());
          if(op!=="account_check_session")await txn.put("accountSessions",next.state);
          return {valid:next.valid};
        });
        return Response.json({ok:true,...result});
      }
      if(op==="admin_get"||op==="admin_save"){
        if(this.env.ADMIN_ENABLED!=="true")throw new BridgeError("ADMIN_DISABLED","Admin access disabled.");
        const result=await this.ctx.storage.transaction(async txn=>{
          const current=await txn.get("settings");
          const report=async()=>{
            const day=utcDay(),daily=await txn.get("daily"),browser=await txn.get("browser");
            return {day,readAttempts:daily?.day===day?daily.total:0,activeReaders:daily?.day===day?Object.keys(daily.users).length:0,
              browserReservedMs:browser?.daily?.day===day?browser.daily.total:0,browserUnresolved:!!browser?.active,browserHalted:!!browser?.halted,
              providerBilledMs:null,providerBillPaise:null,providerBillingVerified:false};
          };
          if(op==="admin_get")return {config:readSettings(current),audit:(await txn.get("settingsAudit"))??[],usage:await report()};
          const next=updateSettings(current,expectedVersion,settings);
          const audit=[{version:next.version,at:next.updatedAt,before:readSettings(current).settings,after:next.settings},...((await txn.get("settingsAudit"))??[])].slice(0,20);
          await txn.put("settings",next);await txn.put("settingsAudit",audit);
          return {config:next,audit,usage:await report()};
        });
        return Response.json({ok:true,...result});
      }
      if(typeof principal!=="string"||!/^[a-f0-9]{64}$/.test(principal))throw new BridgeError("INVALID_REQUEST","Invalid principal.");
      if(op==="request_admit"){
        await this.ctx.storage.transaction(async txn=>{
          const next=admitRequest(await txn.get("requestRate"),principal,Date.now());
          await txn.put("requestRate",next);
        });
        return Response.json({ok:true});
      }
      if(["browser_reserve","browser_attach","browser_finish"].includes(op)){
        const result=await this.ctx.storage.transaction(async txn=>{
          const old=await txn.get("browser");
          const config=readSettings(await txn.get("settings")).settings;
          let next;
          if(op==="browser_reserve"){
            if(this.env.EXECUTION_ENABLED!=="true"||this.env.BROWSER_VERIFIED!=="true")throw new BridgeError("BROWSER_DISABLED","Provider gate closed.");
            next=reserveBrowser(old,principal,jobId,Date.now(),config.beta,config.launchDraft);
          }else if(op==="browser_attach")next=attachSession(old,principal,jobId,sessionId);
          else next=finishBrowser(old,principal,jobId,{closed,elapsedMs},Date.now());
          await txn.put("browser",next);
          return {reserved:op==="browser_reserve",halted:next.halted,active:!!next.active};
        });
        return Response.json({ok:true,...result});
      }
      if(op==="status"){
        const result=await this.ctx.storage.transaction(async txn=>{const beta=readSettings(await txn.get("settings")).settings.beta;return {...quotaStatus(await txn.get("daily"),principal,utcDay(),beta),...browserStatus(await txn.get("browser"),principal,Date.now(),beta)};});
        return Response.json({ok:true,...result,remainingReads:this.env.EXECUTION_ENABLED==="true"?result.remainingReads:0,browserEnabled:this.env.EXECUTION_ENABLED==="true"&&this.env.BROWSER_VERIFIED==="true"&&result.browserEnabled});
      }
      if(op!=="reserve")throw new BridgeError("INVALID_REQUEST","Unknown operation.");
      if(this.env.EXECUTION_ENABLED!=="true")throw new BridgeError("EXECUTION_DISABLED","Execution is disabled.");
      const result=await this.ctx.storage.transaction(async txn=>{
        const beta=readSettings(await txn.get("settings")).settings.beta;
        const currentDay=utcDay();
        const state=reserveReads(await txn.get("daily"),principal,count,currentDay,beta);
        await txn.put("daily",state);
        return quotaStatus(state,principal,currentDay,beta);
      });
      return Response.json({ok:true,...result});
    }catch(e){return Response.json({ok:false,error:e instanceof BridgeError?{code:e.code,message:e.message}:{code:"QUOTA_UNAVAILABLE",message:"Quota unavailable."}},{status:409});}
  }
}
export async function quotaCall(env,op,principal,count,extra={}) {
  try{
    const stub=env.QUOTA.get(env.QUOTA.idFromName("global-v1"));
    const res=await stub.fetch("https://quota.internal/",{method:"POST",body:JSON.stringify({op,principal,count,...extra}),headers:{"content-type":"application/json"}});
    const data=await res.json();
    if(!res.ok||data.ok!==true)throw new BridgeError(data.error?.code??"QUOTA_UNAVAILABLE",data.error?.message??"Quota unavailable.");
    return data;
  }catch(e){if(e instanceof BridgeError)throw e;throw new BridgeError("QUOTA_UNAVAILABLE","Quota unavailable; no execution started.");}
}
