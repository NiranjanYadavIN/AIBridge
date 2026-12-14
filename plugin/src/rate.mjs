import {BridgeError} from "./policy.mjs";
export const RATE_LIMITS=Object.freeze({principal:30,global:120,windowMs:60000});
export function admitRequest(previous,principal,now=Date.now()){
 if(!/^[a-f0-9]{64}$/.test(principal)||typeof principal!=="string"||!Number.isSafeInteger(now)||now<0)throw new BridgeError("INVALID_REQUEST","Invalid rate admission.");
 const minute=Math.floor(now/RATE_LIMITS.windowMs);
 const s=previous?.minute===minute?previous:{minute,total:0,users:{}};
 const count=s.users[principal]??0;
 if(!Number.isSafeInteger(s.total)||s.total<0||!Number.isSafeInteger(count)||count<0)throw new BridgeError("QUOTA_UNAVAILABLE","Invalid rate state.");
 if(s.total>=RATE_LIMITS.global||count>=RATE_LIMITS.principal)throw new BridgeError("RATE_LIMIT","Request limit reached; retry after one minute.");
 return {minute,total:s.total+1,users:{...s.users,[principal]:count+1}};
}
