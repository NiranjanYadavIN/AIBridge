// Sandbox accounting kernel. Not connected to production execution, payment gateway, or MCP.
// Amounts are integer paise; credit balances are integer milli-credits. No cash transfers.
import {BridgeError} from "./policy.mjs";
import {defaults,readSettings} from "./settings.mjs";
const fail=(code,message)=>{throw new BridgeError(code,message);};
const id=x=>typeof x==="string"&&/^[A-Za-z0-9_-]{1,128}$/.test(x);
const principal=x=>typeof x==="string"&&/^[a-f0-9]{64}$/.test(x);
const int=(x,min,max)=>Number.isSafeInteger(x)&&x>=min&&x<=max;
const MAX_BALANCE=10000000000;
const walletKey=p=>"wallet:"+p;
const orderKey=x=>"order:"+x;
const paymentKey=x=>"payment:"+x;
export function quotePack(settings,pack,version=0){
 if(!["starter","power"].includes(pack))fail("INVALID_PACK","Unsupported pack.");
 const s=settings.launchDraft;
 const amountPaise=s[pack+"PricePaise"],credits=s[pack+"Credits"];
 if(!int(amountPaise,1,10000000)||!int(credits,1,1000000)||!int(s.promoCredits,0,1000000)||!int(s.paidCreditValidityDays,0,3650))fail("INVALID_PRICE","Invalid pricing configuration.");
 return {pack,amountPaise,currency:"INR",milliCredits:(credits+s.promoCredits)*1000,validityDays:s.paidCreditValidityDays,version};
}
export const emptyWallet=()=>({lots:[],frozen:false});
function totals(w,now){
 return {availableMilliCredits:w.frozen?0:w.lots.filter(l=>l.expiresAt===null||l.expiresAt>now).reduce((a,l)=>a+l.remaining,0),frozen:w.frozen};
}
function checkedNow(now){if(!int(now,0,8640000000000000))fail("INVALID_TIME","Invalid time.");}
export class SandboxBilling {
 constructor(storage){this.storage=storage;}
 async createOrder({orderId,owner,pack,now=Date.now(),settings=defaults(),version=0}){
  checkedNow(now);if(!id(orderId)||!principal(owner))fail("INVALID_ORDER","Invalid order.");
  const quote=quotePack(settings,pack,version);
  return this.storage.transaction(async tx=>{
   const old=await tx.get(orderKey(orderId));
   if(old){if(old.owner!==owner||old.quote.pack!==pack)fail("ORDER_CONFLICT","Order already exists.");return old;}
   const order={orderId,owner,quote,status:"CREATED",createdAt:now,providerOrderId:null,paymentId:null};
   await tx.put(orderKey(orderId),order);return order;
  });
 }
 async bindProviderOrder({orderId,providerOrderId}){
  if(!id(orderId)||!id(providerOrderId))fail("INVALID_ORDER","Invalid order identifiers.");
  return this.storage.transaction(async tx=>{
   const order=await tx.get(orderKey(orderId));
   if(!order||order.status!=="CREATED")fail("ORDER_CONFLICT","Order unavailable.");
   const k="provider-order:"+providerOrderId,existing=await tx.get(k);
   if((existing&&existing!==orderId)||(order.providerOrderId&&order.providerOrderId!==providerOrderId))fail("ORDER_CONFLICT","Provider order already bound.");
   order.providerOrderId=providerOrderId;await tx.put(k,orderId);await tx.put(orderKey(orderId),order);return order;
  });
 }
 // Only an authenticated server-side provider adapter may produce this normalized evidence.
 // A browser callback, claimed success or an authorized-but-uncaptured payment is not sufficient.
 async confirmCaptured({providerOrderId,paymentId,amountPaise,currency,status,now=Date.now()}){
  checkedNow(now);
  if(!id(providerOrderId)||!id(paymentId)||status!=="captured"||currency!=="INR"||!int(amountPaise,1,10000000))fail("PAYMENT_NOT_CONFIRMED","Invalid capture evidence.");
  return this.storage.transaction(async tx=>{
   const oid=await tx.get("provider-order:"+providerOrderId),order=oid&&await tx.get(orderKey(oid));
   if(!order||order.quote.amountPaise!==amountPaise||order.quote.currency!==currency)fail("PAYMENT_MISMATCH","Payment does not match the order.");
   const existing=await tx.get(paymentKey(paymentId));
   if(existing){if(existing!==oid||order.paymentId!==paymentId)fail("PAYMENT_CONFLICT","Payment already belongs to another order.");return {duplicate:true,orderId:oid,status:order.status};}
   if(order.status!=="CREATED"||order.paymentId)fail("PAYMENT_CONFLICT","Order already settled.");
   const w=(await tx.get(walletKey(order.owner)))??emptyWallet();
   if(w.frozen||w.lots.length>=500||w.lots.reduce((a,l)=>a+l.remaining,0)+order.quote.milliCredits>MAX_BALANCE)fail("REVIEW_REQUIRED","Wallet capacity or review limit reached.");
   const expiry=order.quote.validityDays===0?null:now+order.quote.validityDays*86400000;
   w.lots.push({orderId:oid,remaining:order.quote.milliCredits,issued:order.quote.milliCredits,expiresAt:expiry});
   order.status="CREDITED";order.paymentId=paymentId;order.creditedAt=now;
   await tx.put(paymentKey(paymentId),oid);await tx.put(orderKey(oid),order);await tx.put(walletKey(order.owner),w);
   return {duplicate:false,orderId:oid,status:order.status};
  });
 }
 async balance(owner,now=Date.now()){
  checkedNow(now);if(!principal(owner))fail("INVALID_OWNER","Invalid owner.");
  return this.storage.transaction(async tx=>totals((await tx.get(walletKey(owner)))??emptyWallet(),now));
 }
 async order(owner,orderId){
  if(!principal(owner)||!id(orderId))fail("INVALID_ORDER","Invalid order.");
  const o=await this.storage.get(orderKey(orderId));
  if(!o||o.owner!==owner)fail("ORDER_NOT_FOUND","Order not found.");
  return {orderId:o.orderId,quote:o.quote,status:o.status};
 }
 // Non-production test spend. No real website task consumes purchased credits in this build.
 async spend({owner,spendId,milliCredits,now=Date.now()}){
  checkedNow(now);if(!principal(owner)||!id(spendId)||!int(milliCredits,1,MAX_BALANCE))fail("INVALID_SPEND","Invalid spend.");
  return this.storage.transaction(async tx=>{
   const key="spend:"+owner+":"+spendId,old=await tx.get(key);
   if(old){if(old!==milliCredits)fail("SPEND_CONFLICT","Spend identifier reused.");return {duplicate:true};}
   const w=(await tx.get(walletKey(owner)))??emptyWallet();
   if(totals(w,now).availableMilliCredits<milliCredits)fail("INSUFFICIENT_CREDITS","Insufficient usable credits.");
   let left=milliCredits;
   for(const lot of [...w.lots].sort((a,b)=>(a.expiresAt??Infinity)-(b.expiresAt??Infinity))){
    if(lot.expiresAt!==null&&lot.expiresAt<=now)continue;
    const n=Math.min(left,lot.remaining);lot.remaining-=n;left-=n;if(!left)break;
   }
   if(left)fail("LEDGER_ERROR","Unable to allocate credit spend.");
   await tx.put(walletKey(owner),w);await tx.put(key,milliCredits);return {duplicate:false};
  });
 }
 // Refund/dispute notice freezes the wallet. Actual refund execution is deliberately absent.
 async flagDispute({paymentId}){
  if(!id(paymentId))fail("INVALID_PAYMENT","Invalid payment.");
  return this.storage.transaction(async tx=>{
   const oid=await tx.get(paymentKey(paymentId)),order=oid&&await tx.get(orderKey(oid));
   if(!order)fail("PAYMENT_NOT_FOUND","Payment not found.");
   const w=await tx.get(walletKey(order.owner));if(!w)fail("LEDGER_ERROR","Wallet missing.");
   w.frozen=true;order.status="REVIEW_REQUIRED";await tx.put(walletKey(order.owner),w);await tx.put(orderKey(oid),order);return {frozen:true};
  });
 }
}
// This class is exported by the LOCAL harness only. It has no production route or binding.
export class BillingSandboxObject{
 constructor(ctx,env){this.ctx=ctx;this.env=env;}
 async fetch(req){
  if(this.env.LOCAL_BILLING_TEST!=="true"||req.method!=="POST")return new Response(null,{status:404});
  const b=new SandboxBilling(this.ctx.storage);
  try{
   const {op,args}=await req.json();let out;
   switch(op){
    case "create":out=await b.createOrder(args);break;
    case "bind":out=await b.bindProviderOrder(args);break;
    case "capture":out=await b.confirmCaptured(args);break;
    case "balance":out=await b.balance(args.owner,args.now);break;
    case "order":out=await b.order(args.owner,args.orderId);break;
    case "spend":out=await b.spend(args);break;
    case "dispute":out=await b.flagDispute(args);break;
    default:fail("INVALID_OPERATION","Unknown sandbox operation.");
   }
   return Response.json(out);
  }catch(e){return Response.json({error:e instanceof BridgeError?e.code:"LEDGER_ERROR"},{status:409});}
 }
}
