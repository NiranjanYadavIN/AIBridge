import {LIMITS, BridgeError} from "./policy.mjs";
export function utcDay(now=Date.now()){return new Date(now).toISOString().slice(0,10);}
// Upfront non-refundable free quota for attempted reads. No monetary charges or paid work.
export function reserveReads(previous, principal, count, day) {
  if(typeof principal!=="string"||!/^[a-f0-9]{64}$/.test(principal)||!Number.isSafeInteger(count)||count<1||count>LIMITS.maxPages) throw new BridgeError("INVALID_REQUEST","Invalid reservation.");
  const state=previous?.day===day ? previous : {day,total:0,users:{}};
  const used=state.users[principal]??0;
  if(!Number.isSafeInteger(state.total)||state.total<0||!Number.isSafeInteger(used)||used<0) throw new BridgeError("QUOTA_UNAVAILABLE","Invalid quota state.");
  if(state.total+count>LIMITS.globalReads||used+count>LIMITS.userReads) throw new BridgeError("QUOTA_EXCEEDED","Daily free read budget exhausted.");
  return {day,total:state.total+count,users:{...state.users,[principal]:used+count}};
}
export function quotaStatus(state, principal, day) {
  const current=state?.day===day?state:{total:0,users:{}};
  return {day,remainingReads:Math.max(0,Math.min(LIMITS.userReads-(current.users[principal]??0),LIMITS.globalReads-current.total)),browserEnabled:false};
}
// The single named DO is authoritative; all user/global updates share one transaction.
// Storage transaction callback may retry, so it performs no network operations.
export class QuotaLedger {
  constructor(ctx,env){this.ctx=ctx;this.env=env;}
  async fetch(request){
    try{
      if(request.method!=="POST")return new Response(null,{status:405});
      const {op,principal,count}=await request.json();
      if(typeof principal!=="string"||!/^[a-f0-9]{64}$/.test(principal))throw new BridgeError("INVALID_REQUEST","Invalid principal.");
      const day=utcDay();
      if(op==="status")return Response.json({ok:true,...quotaStatus(await this.ctx.storage.get("daily"),principal,day)});
      if(op!=="reserve")throw new BridgeError("INVALID_REQUEST","Unknown operation.");
      if(this.env.EXECUTION_ENABLED!=="true")throw new BridgeError("EXECUTION_DISABLED","Execution is disabled.");
      const result=await this.ctx.storage.transaction(async txn=>{
        const state=reserveReads(await txn.get("daily"),principal,count,day);
        await txn.put("daily",state);
        return quotaStatus(state,principal,day);
      });
      return Response.json({ok:true,...result});
    }catch(e){return Response.json({ok:false,error:e instanceof BridgeError?{code:e.code,message:e.message}:{code:"QUOTA_UNAVAILABLE",message:"Quota unavailable."}},{status:409});}
  }
}
export async function quotaCall(env,op,principal,count) {
  try{
    const stub=env.QUOTA.get(env.QUOTA.idFromName("global-v1"));
    const res=await stub.fetch("https://quota.internal/",{method:"POST",body:JSON.stringify({op,principal,count}),headers:{"content-type":"application/json"}});
    const data=await res.json();
    if(!res.ok||data.ok!==true)throw new BridgeError(data.error?.code??"QUOTA_UNAVAILABLE",data.error?.message??"Quota unavailable.");
    return data;
  }catch(e){if(e instanceof BridgeError)throw e;throw new BridgeError("QUOTA_UNAVAILABLE","Quota unavailable; no execution started.");}
}
