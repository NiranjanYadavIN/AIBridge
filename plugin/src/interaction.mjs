import {z} from "zod";
import {BridgeError} from "./policy.mjs";

// Fixed, owner-test fixture contract. No public browser actions are registered.
// No arbitrary selectors, JS, password, file, payment or form-submit actions.
export const FIXTURE_URL="https://aibridge-fixture.com/catalog";
const controls=Object.freeze({
  query:{selector:"#fixture-query",kind:"fill",tag:"INPUT",type:"text"},
  region:{selector:"#fixture-region",kind:"select",tag:"SELECT",options:["north","south"]},
  includeDetails:{selector:"#fixture-details",kind:"check",tag:"INPUT",type:"checkbox"},
  preview:{selector:"#fixture-preview",kind:"click",tag:"BUTTON",type:"button"}
});
const key=z.enum(["query","region","includeDetails","preview"]);
const handle=z.string().uuid();
const stepSchema=z.discriminatedUnion("action",[
 z.object({action:z.literal("fill"),handle,value:z.string().min(1).max(160).refine(s=>!/[\u0000-\u001f\u007f]/u.test(s))}).strict(),
 z.object({action:z.literal("select"),handle,value:z.enum(["north","south"])}).strict(),
 z.object({action:z.literal("check"),handle,value:z.boolean()}).strict(),
 z.object({action:z.literal("click"),handle}).strict()
]);
const planSchema=z.object({generation:z.string().uuid(),steps:z.array(stepSchema).min(1).max(8)}).strict();
const deny=(code,msg)=>{throw new BridgeError(code,msg);};
const ensurePage=async(call)=>{
 const r=await call("Runtime.evaluate",{expression:"({url:location.href,ready:document.readyState,fixture:document.documentElement.getAttribute('data-aibridge-fixture')})",returnByValue:true},1500);
 if(r.exceptionDetails||r.result?.value?.url!==FIXTURE_URL||r.result.value.ready!=="complete"||r.result.value.fixture!=="interaction-v1")deny("FIXTURE_MISMATCH","Interaction fixture unavailable or changed.");
};
const INSPECT_FN=`function(spec,url){
 if(location.href!==url||!this.isConnected||this.ownerDocument!==document||document.querySelectorAll(spec.selector).length!==1||document.querySelector(spec.selector)!==this||this.tagName!==spec.tag||(spec.type&&this.type!==spec.type))return {ok:false};
 const r=this.getBoundingClientRect(),s=getComputedStyle(this);
 if(!r.width||!r.height||s.visibility!=="visible"||s.display==="none"||this.closest('[hidden],[inert]')||this.disabled||this.matches(':disabled')||this.getAttribute("aria-disabled")==="true"||this.readOnly)return {ok:false};
 return {ok:true};
}`;
const ACTION_FN=`function(spec,url,step){
 if(location.href!==url||!this.isConnected||this.ownerDocument!==document||document.querySelectorAll(spec.selector).length!==1||document.querySelector(spec.selector)!==this||this.tagName!==spec.tag||(spec.type&&this.type!==spec.type))return {ok:false};
 const rect=this.getBoundingClientRect(),style=getComputedStyle(this);
 if(!rect.width||!rect.height||style.visibility!=="visible"||style.display==="none"||this.closest('[hidden],[inert]')||this.disabled||this.matches(':disabled')||this.getAttribute("aria-disabled")==="true"||this.readOnly)return {ok:false};
 if(step.action==="fill"&&spec.kind==="fill"){
   this.focus();Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value").set.call(this,step.value);
   this.dispatchEvent(new Event("input",{bubbles:true}));this.dispatchEvent(new Event("change",{bubbles:true}));
   return {ok:this.isConnected&&this.value===step.value};
 }
 if(step.action==="select"&&spec.kind==="select"){
   const option=Array.from(this.options).find(o=>o.value===step.value&&!o.disabled&&!o.closest("optgroup[disabled]"));
   if(!option||!spec.options.includes(step.value))return {ok:false};
   this.value=step.value;this.dispatchEvent(new Event("input",{bubbles:true}));this.dispatchEvent(new Event("change",{bubbles:true}));
   return {ok:this.isConnected&&this.value===step.value};
 }
 if(step.action==="check"&&spec.kind==="check"){
   if(this.checked!==step.value)this.click();
   return {ok:this.isConnected&&this.checked===step.value};
 }
 if(step.action==="click"&&spec.kind==="click"&&this.type==="button"){
   this.click();return {ok:true};
 }
 return {ok:false};
}`;
async function invoke(call,objectId,fn,args){
 const r=await call("Runtime.callFunctionOn",{objectId,functionDeclaration:fn,arguments:args.map(value=>({value})),returnByValue:true},1500);
 if(r.exceptionDetails||r.result?.value?.ok!==true)deny("ELEMENT_UNAVAILABLE","Element changed, is disabled, or action did not produce the expected value.");
}
export async function inspectFixture(call){
 await ensurePage(call);
 const generation=crypto.randomUUID(),items=new Map(),objectGroup="aibridge-fixture-"+generation;
 try{
  for(const [name,spec] of Object.entries(controls)){
   // Selectors come exclusively from the fixed server-side contract.
   const r=await call("Runtime.evaluate",{expression:"document.querySelector("+JSON.stringify(spec.selector)+")",objectGroup,returnByValue:false},1500);
   const objectId=r.result?.objectId;
   if(r.exceptionDetails||!objectId)deny("ELEMENT_UNAVAILABLE","Required fixture element missing.");
   await invoke(call,objectId,INSPECT_FN,[spec,FIXTURE_URL]);
   items.set(crypto.randomUUID(),{name,spec,objectId});
  }
  return {generation,items,objectGroup,used:false};
 }catch(e){try{await call("Runtime.releaseObjectGroup",{objectGroup},1000);}catch{}throw e;}
}
export function publicSnapshot(snapshot){
 return {generation:snapshot.generation,elements:[...snapshot.items].map(([handle,v])=>({handle,key:v.name,action:v.spec.kind,...(v.spec.options?{options:v.spec.options}: {})}))};
}
export async function closeSnapshot(call,snapshot){
 snapshot.used=true;
 await call("Runtime.releaseObjectGroup",{objectGroup:snapshot.objectGroup},1000);
}
export async function executeFixtureSteps(call,snapshot,input,{now=Date.now,deadlineAt=Date.now()+8000}={}){
 const plan=planSchema.safeParse(input);
 if(!plan.success)deny("INVALID_PLAN","Only bounded typed fixture steps are accepted.");
 if(snapshot.used||plan.data.generation!==snapshot.generation)deny("STALE_SNAPSHOT","Snapshot expired or already used.");
 // Entire plan is checked before any interaction.
 for(const s of plan.data.steps){
   const target=snapshot.items.get(s.handle);
   if(!target||target.spec.kind!==s.action)deny("INVALID_HANDLE","Handle does not match the inspected element and action.");
 }
 snapshot.used=true;
 const completed=[];
 for(const s of plan.data.steps){
   if(now()>=deadlineAt)deny("INTERACTION_TIMEOUT","Interaction deadline reached.");
   await ensurePage(call);
   const target=snapshot.items.get(s.handle);
   await invoke(call,target.objectId,ACTION_FN,[target.spec,FIXTURE_URL,s]);
   await ensurePage(call);
   completed.push({key:target.name,action:s.action,verified:s.action!=="click"});
 }
 // Button click is an event dispatch, not proof of an external outcome. Fixture preview is checked separately.
 const result=await call("Runtime.evaluate",{expression:"({preview:document.getElementById('fixture-result')?.textContent?.slice(0,300),submits:Number(document.documentElement.getAttribute('data-submits')||0)})",returnByValue:true},1500);
 if(result.exceptionDetails||result.result?.value?.submits!==0)deny("UNEXPECTED_SUBMISSION","Fixture form submission detected.");
 return {status:"SUCCEEDED",completed,preview:result.result.value.preview??null,externalSubmission:false};
}
