import test from "node:test";
import assert from "node:assert/strict";
import {quotePack} from "../src/billing-sandbox.mjs";
import {verifyWebhookHmac} from "../src/webhook-verification.mjs";
import {defaults} from "../src/settings.mjs";
import {createHmac} from "node:crypto";
test("quotes snapshot integer pricing without floating point",()=>{
 const s=defaults();
 assert.deepEqual(quotePack(s,"starter",3),{pack:"starter",amountPaise:19900,currency:"INR",milliCredits:400000,validityDays:0,version:3});
 assert.equal(quotePack(s,"power").milliCredits,1000000);
 s.launchDraft.starterPricePaise=29900;assert.equal(quotePack(s,"starter").amountPaise,29900);
 assert.throws(()=>quotePack(s,"unlimited"));
 s.launchDraft.starterPricePaise=1.5;assert.throws(()=>quotePack(s,"starter"));
});
test("raw body HMAC rejects edited body, wrong secret and invalid signature",async()=>{
 const secret="local-fixture-only-webhook-secret",raw=new TextEncoder().encode('{"status":"captured"}');
 const sig=createHmac("sha256",secret).update(raw).digest("hex");
 assert.equal(await verifyWebhookHmac(raw,sig,secret),true);
 assert.equal(await verifyWebhookHmac(new TextEncoder().encode('{"status":"authorized"}'),sig,secret),false);
 assert.equal(await verifyWebhookHmac(raw,sig,"different-fixture-secret"),false);
 assert.equal(await verifyWebhookHmac(raw,"invalid",secret),false);
});
