import {z} from "zod";
import {BridgeError,LIMITS} from "./policy.mjs";
const int=(max,min=0)=>z.number().int().min(min).max(max);
// Separate live beta controls from commercial drafts. No money or browser execution in this release.
export const settingsSchema=z.object({
  beta:z.object({readsEnabled:z.boolean(),userReads:int(LIMITS.userReads),globalReads:int(LIMITS.globalReads)}).strict(),
  launchDraft:z.object({
    freeRegistration:z.boolean(),freeDailyReads:int(10000),
    welcomeBrowserSeconds:int(36000),welcomeFrequency:z.enum(["once","monthly"]),welcomeValidityDays:int(3650,1),
    monthlyFreeBudgetPaise:int(100000000),
    starterPricePaise:int(10000000,1),starterCredits:int(1000000,1),
    powerPricePaise:int(10000000,1),powerCredits:int(1000000,1),
    browserMilliCreditsPerMinute:int(1000000,1),liteMilliCreditsPerRead:int(1000000,1),
    promoCredits:int(1000000),paidCreditValidityDays:int(3650)
  }).strict()
}).strict();
export const defaults=()=>({beta:{readsEnabled:true,userReads:50,globalReads:500},launchDraft:{freeRegistration:true,freeDailyReads:10,welcomeBrowserSeconds:120,welcomeFrequency:"once",welcomeValidityDays:30,monthlyFreeBudgetPaise:50000,starterPricePaise:19900,starterCredits:400,powerPricePaise:49900,powerCredits:1000,browserMilliCreditsPerMinute:1000,liteMilliCreditsPerRead:200,promoCredits:0,paidCreditValidityDays:0}});
export function readSettings(raw){
  if(raw===undefined)return {version:0,updatedAt:null,settings:defaults()};
  if(!Number.isSafeInteger(raw?.version)||raw.version<1||typeof raw.updatedAt!=="string")throw new BridgeError("CONFIG_ERROR","Stored settings are invalid.");
  const result=settingsSchema.safeParse(raw.settings);
  if(!result.success)throw new BridgeError("CONFIG_ERROR","Stored settings are invalid.");
  return {...raw,settings:result.data};
}
export function updateSettings(raw,expectedVersion,input,now=new Date().toISOString()){
  const old=readSettings(raw);
  if(expectedVersion!==old.version)throw new BridgeError("VERSION_CONFLICT","Settings changed. Reload before saving.");
  const result=settingsSchema.safeParse(input);
  if(!result.success)throw new BridgeError("INVALID_SETTINGS","Invalid or out-of-range settings.");
  if(result.data.beta.userReads>result.data.beta.globalReads)throw new BridgeError("INVALID_SETTINGS","Per-user limit cannot exceed global limit.");
  return {version:old.version+1,updatedAt:now,settings:result.data};
}
